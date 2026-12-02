"""Fetches link previews and pictures for FluidMessages Web, so the browser never contacts other sites directly.

Only public HTTPS addresses are allowed: every hop is resolved first and refused if it points at a private,
loopback, link-local, or otherwise reserved address, and the connection goes to the address that was checked.
"""
import html
import http.client
import ipaddress
import re
import socket
import ssl
import time

import tor_route
from urllib.parse import urljoin, urlsplit

_CACHE = {}
_CACHE_SECONDS = 3600


class Refused(Exception):
    pass


def _public_address(host, port):
    try:
        infos = socket.getaddrinfo(host, port, type=socket.SOCK_STREAM)
    except socket.gaierror as error:
        raise Refused("unknown host") from error
    if not infos:
        raise Refused("unknown host")
    for family, _, _, _, address in infos:
        if not public(ipaddress.ip_address(address[0].split("%")[0])):
            raise Refused("not a public address")
    family, _, _, _, address = infos[0]
    return family, address


# IPv6 ranges that carry an IPv4 address inside them, which could point back at a private network.
_EMBEDDING = [ipaddress.ip_network(net) for net in ("64:ff9b::/96", "64:ff9b:1::/48", "2002::/16", "2001::/32", "::ffff:0:0/96")]


def public(ip):
    if ip.version == 6:
        # NAT64 (IPv6-only networks) reaches IPv4 sites this way; it's as public as the address inside.
        if any(ip in net for net in _EMBEDDING[:2]):
            return public(ipaddress.IPv4Address(int(ip) & 0xFFFFFFFF))
        mapped = ip.ipv4_mapped or ip.sixtofour or (ip.teredo[1] if ip.teredo else None)
        if mapped is not None and not public(mapped):
            return False
    return ip.is_global and not (ip.is_multicast or ip.is_reserved or ip.is_unspecified)


def _public_literal(host):
    """False for an IP address that isn't public; names are left to Tor."""
    try:
        return public(ipaddress.ip_address(host.strip("[]")))
    except ValueError:
        return True


class _Pinned(http.client.HTTPSConnection):
    """An HTTPS connection to an address that was already checked, with the hostname kept for the certificate."""

    def __init__(self, host, port, family, address, timeout):
        super().__init__(host, port, timeout=timeout, context=ssl.create_default_context())
        self._family, self._address = family, address

    def connect(self):
        raw = socket.socket(self._family, socket.SOCK_STREAM)
        raw.settimeout(self.timeout)
        raw.connect(self._address)
        self.sock = self._context.wrap_socket(raw, server_hostname=self.host)


def fetch(url, limit, accept, stop=None):
    """Returns (final url, content type, body bytes). Follows up to four redirects, each one checked again.
    With stop, returns (url, "", b"") as soon as stop(url) is true, without asking that address."""
    for _ in range(5):
        if stop and stop(url):
            return url, "", b""
        parts = urlsplit(url)
        if parts.scheme != "https" or not parts.hostname or parts.username or parts.password:
            raise Refused("only https links")
        try:
            port = parts.port or 443
        except ValueError as error:
            raise Refused("invalid port") from error
        # Ordinary web ports only, so links can't be used to probe other services.
        if port not in (443, 8443):
            raise Refused("only standard https ports")
        if tor_route.enabled():
            # Through Tor nothing is looked up here (no DNS leak), and Tor's exits can't reach your network.
            if tor_route.local_host(parts.hostname) or not _public_literal(parts.hostname):
                raise Refused("not a public address")
            connection = tor_route.HTTPSConnection(parts.hostname, port, timeout=10, context=ssl.create_default_context())
        else:
            family, address = _public_address(parts.hostname, port)
            connection = _Pinned(parts.hostname, port, family, address, 10)
        path = (parts.path or "/") + ("?" + parts.query if parts.query else "")
        try:
            connection.request("GET", path, headers={"User-Agent": tor_route.BROWSER_USER_AGENT,
                                                     "Accept": accept, "Accept-Encoding": "identity"})
            response = connection.getresponse()
            if response.status in (301, 302, 303, 307, 308):
                location = response.getheader("Location")
                if not location:
                    raise Refused("redirect without a location")
                url = urljoin(url, location)
                continue
            if response.status != 200:
                raise Refused("status %d" % response.status)
            length = response.getheader("Content-Length")
            if length and length.isdigit() and int(length) > limit:
                raise Refused("too large")
            body = response.read(limit + 1)
            if len(body) > limit:
                raise Refused("too large")
            return url, (response.getheader("Content-Type") or "").split(";")[0].strip().lower(), body
        finally:
            connection.close()
    raise Refused("too many redirects")


MAP_SHORT_HOSTS = ("maps.app.goo.gl", "goo.gl", "maps.apple")


def expand_map_link(url):
    """The full link a short map link stands for. Only the short-link hosts are asked; the first address elsewhere is
    returned without being opened, and Google's consent page hands back the link it was given."""
    host = (urlsplit(url).hostname or "").lower()
    if host not in MAP_SHORT_HOSTS:
        raise Refused("not a short map link")

    def elsewhere(target):
        return (urlsplit(target).hostname or "").lower() not in MAP_SHORT_HOSTS

    final, _, _ = fetch(url, 256 * 1024, "text/html", stop=elsewhere)
    if final == url:
        raise Refused("the short link didn't point anywhere")
    return final


def _meta(page, *names):
    for name in names:
        for tag in re.findall(r"<meta[^>]+>", page, re.I):
            if re.search(r"""(?:property|name)\s*=\s*["']%s["']""" % re.escape(name), tag, re.I):
                content = re.search(r"""content\s*=\s*["']([^"']*)["']""", tag, re.I)
                if content and content.group(1).strip():
                    return html.unescape(content.group(1).strip())
    return ""


def preview(url):
    """Title, description, picture, and site name from a page's Open Graph tags, cached for an hour."""
    cached = _CACHE.get(url)
    if cached and time.time() - cached[0] < _CACHE_SECONDS:
        return cached[1]
    result = None
    try:
        final, kind, body = fetch(url, 512 * 1024, "text/html")
        if "html" in kind:
            page = body.decode("utf-8", "replace")
            title = _meta(page, "og:title", "twitter:title")
            if not title:
                match = re.search(r"<title[^>]*>([^<]{1,300})</title>", page, re.I)
                title = html.unescape(match.group(1).strip()) if match else ""
            image = _meta(page, "og:image:secure_url", "og:image", "twitter:image")
            image = urljoin(final, image) if image else ""
            if title:
                result = {"url": url, "title": title[:200], "description": _meta(page, "og:description", "description")[:300],
                          "image": image if image.startswith("https://") else "",
                          "site": _meta(page, "og:site_name") or (urlsplit(final).hostname or "").removeprefix("www.")}
    except (Refused, OSError, http.client.HTTPException, ValueError):
        result = None
    if len(_CACHE) > 500:
        _CACHE.clear()
    _CACHE[url] = (time.time(), result)
    return result


def picture(url):
    """A picture or GIF from a public HTTPS address, at most 15 MB. Returns (content type, bytes) or None."""
    try:
        _, kind, body = fetch(url, 15 * 1024 * 1024, "image/*")
    except (Refused, OSError, http.client.HTTPException, ValueError):
        return None
    # Only raster formats browsers decode as pictures; never SVG or anything that could run as a page.
    if kind not in ("image/png", "image/jpeg", "image/gif", "image/webp", "image/avif"):
        return None
    return kind, body


# An API address in place of Tenor's or GIPHY's own (the phone's GifSettings.apiBase): https, a host name, and an
# optional path, with no query, user, or fragment. fetch() still refuses anything that isn't a public address.
GIF_API = re.compile(r"https://[A-Za-z0-9](?:[A-Za-z0-9-]{0,62}[A-Za-z0-9])?(?:\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,62}[A-Za-z0-9])?)+(?::443)?(?:/[A-Za-z0-9._~-]+)*/?")


def gif_api_base(value):
    """The API address without its trailing slash, or "" for the service's own (also for anything not allowed)."""
    value = (value or "").strip()
    return value.rstrip("/") if GIF_API.fullmatch(value) else ""


def gif_search(provider, query, key, stickers, base=""):
    """Searches Tenor or GIPHY with the person's own API key, at the service's own address or a compatible one."""
    import json
    from urllib.parse import quote
    q, k = quote(query.strip()), quote(key.strip())
    base = gif_api_base(base)
    if provider == "tenor":
        media = "tinygif_transparent,gif_transparent" if stickers else "tinygif,gif"
        path = ("/v2/featured?" if not query.strip() else "/v2/search?q=%s&" % q)
        url = "%s%skey=%s&client_key=fluidmessages&limit=30&contentfilter=medium&media_filter=%s%s" % (
            base or "https://tenor.googleapis.com", path, k, media, "&searchfilter=sticker" if stickers else "")
    elif provider == "giphy":
        kind = "stickers" if stickers else "gifs"
        path = ("/v1/%s/trending?" % kind) if not query.strip() else ("/v1/%s/search?q=%s&" % (kind, q))
        url = "%s%sapi_key=%s&limit=30&rating=pg-13" % (base or "https://api.giphy.com", path, k)
    else:
        return []
    try:
        _, _, body = fetch(url, 2_000_000, "application/json")
        data = json.loads(body)
    except (Refused, OSError, http.client.HTTPException, ValueError):
        return []
    results = []
    if provider == "tenor":
        for item in data.get("results", []):
            formats = item.get("media_formats", {})
            small = formats.get("tinygif_transparent" if stickers else "tinygif") or {}
            full = formats.get("gif_transparent" if stickers else "gif") or small
            if small.get("url") and full.get("url"):
                results.append({"preview": small["url"], "send": full["url"]})
    else:
        for item in data.get("data", []):
            images = item.get("images", {})
            small = images.get("fixed_width_small") or images.get("fixed_width") or {}
            full = images.get("downsized") or images.get("original") or small
            if small.get("url") and full.get("url"):
                results.append({"preview": small["url"], "send": full["url"].split("?")[0]})
    return [item for item in results if item["preview"].startswith("https://") and item["send"].startswith("https://")]
