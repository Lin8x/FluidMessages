'use strict';
// Map links from any maps app, read into a place (coordinates, a search, or both) and written back out for any other
// maps app. The phone has the same rules in MapLinks.kt; both read app/src/test/resources/map-links.json.

const MAP_APPS = [['DEVICE', 'Maps app'], ['GOOGLE', 'Google Maps'], ['APPLE', 'Apple Maps'], ['OSM', 'OpenStreetMap'], ['WAZE', 'Waze']];
// The setting for each (Settings → Media, GIFs, and fun → Map links); every one is on unless turned off.
const MAP_APP_PREFS = {DEVICE: 'mapDevice', GOOGLE: 'mapGoogle', APPLE: 'mapApple', OSM: 'mapOsm', WAZE: 'mapWaze'};
const MAP_TOKEN = /\bgeo:[^\s<>"]+|\bhttps?:\/\/[^\s<>"]+/gi;
const MAP_PAIR = /^\s*(-?\d{1,3}(?:\.\d+)?)\s*[,~]\s*(-?\d{1,3}(?:\.\d+)?)(?:\D.*)?$/;
const MAP_WHOLE = /^\s*(-?\d{1,2}\.\d{3,})\s*,\s*(-?\d{1,3}\.\d{3,})\s*$/;
const MAP_GOOGLE_HOST = /^(?:maps\.)?google\.(?:com|[a-z]{2,3}|co\.[a-z]{2}|com\.[a-z]{2})$/;

function mapDecode(text) {
  try { return decodeURIComponent(text.replace(/\+/g, '%2B')).replace(/\+/g, ' '); } catch (error) { return text.replace(/\+/g, ' '); }
}

function mapPoint(lat, lon, name, link) {
  const a = Number(lat), b = Number(lon);
  if (!/^-?\d/.test(String(lat)) || !/^-?\d/.test(String(lon)) || !isFinite(a) || !isFinite(b)) return null;
  if (a < -90 || a > 90 || b < -180 || b > 180) return null;
  return {lat: a, lon: b, name: name || '', link, short: false};
}

function mapSearch(name, link) {
  const value = (name || '').trim();
  return value && value.length <= 300 ? {lat: null, lon: null, name: value, link, short: false} : null;
}

function readGeo(link) {
  const body = link.slice(4);
  const query = body.includes('?') ? body.slice(body.indexOf('?') + 1) : '';
  const head = body.split('?')[0].split(';')[0];
  const qPart = query.split('&').find((part) => part.startsWith('q='));
  const q = qPart ? mapDecode(qPart.slice(2)) : '';
  const label = (/\(([^)]*)\)\s*$/.exec(q) || [])[1] || '';
  const inQ = MAP_PAIR.exec(q);
  if (inQ) { const spot = mapPoint(inQ[1], inQ[2], label, link); if (spot) return spot; }
  const m = MAP_PAIR.exec(head);
  if (!m) return mapSearch(q, link);
  if (Number(m[1]) === 0 && Number(m[2]) === 0 && q.trim()) return mapSearch(q, link);
  return mapPoint(m[1], m[2], label, link);
}

function readMapLink(link) {
  if (/^geo:/i.test(link)) return readGeo(link);
  const scheme = /^https?:\/\//i.exec(link);
  if (!scheme) return null;
  const rest = link.slice(scheme[0].length);
  let hostEnd = rest.search(/[/?#]/);
  if (hostEnd < 0) hostEnd = rest.length;
  const host = rest.slice(0, hostEnd).split('@').pop().split(':')[0].toLowerCase().replace(/^www\./, '');
  const after = rest.slice(hostEnd);
  const beforeHash = after.split('#')[0];
  const path = beforeHash.split('?')[0];
  const queryText = beforeHash.includes('?') ? beforeHash.slice(beforeHash.indexOf('?') + 1) : '';
  const params = queryText.split('&').filter((part) => part.includes('=') && part.indexOf('=') > 0)
    .map((part) => [part.slice(0, part.indexOf('=')), mapDecode(part.slice(part.indexOf('=') + 1))]);
  const q = (name) => { const found = params.find((entry) => entry[0] === name); return found && found[1].trim() ? found[1] : null; };
  const fromValues = (...names) => {
    for (const name of names) {
      const value = q(name);
      const m = value && MAP_PAIR.exec(value);
      if (m) { const spot = mapPoint(m[1], m[2], '', link); if (spot) return spot; }
    }
    return null;
  };
  const re = (pattern, text, name) => { const m = pattern.exec(text); return m ? mapPoint(m[1], m[2], name || '', link) : null; };
  if (host === 'consent.google.com') return q('continue') ? readMapLink(q('continue')) : null;
  if (host === 'maps.app.goo.gl' || (host === 'goo.gl' && path.startsWith('/maps'))) return {lat: null, lon: null, name: '', link, short: true};
  if (host === 'maps.apple' && path.startsWith('/p/')) return {lat: null, lon: null, name: '', link, short: true};
  if (MAP_GOOGLE_HOST.test(host) && (host.startsWith('maps.') || path.startsWith('/maps'))) {
    const place = /\/maps\/(?:place|search)\/([^/@]+)/.exec(path);
    let name = place ? mapDecode(place[1].replace(/\+/g, ' ')).trim() : '';
    if (MAP_PAIR.test(name)) name = '';
    return re(/!3d(-?\d{1,3}\.\d+)!4d(-?\d{1,3}\.\d+)/, link, name)
      || fromValues('q', 'query', 'll', 'destination', 'daddr', 'center')
      || re(/\/@(-?\d{1,3}\.\d+),(-?\d{1,3}\.\d+)/, path, name)
      || mapSearch(name || q('q') || q('query') || q('destination') || q('daddr') || '', link);
  }
  if (host === 'maps.apple.com' || host === 'maps.apple') {
    const spot = fromValues('ll', 'coordinate', 'q', 'daddr', 'sll', 'center');
    if (spot) { const qq = q('q'); spot.name = q('name') || (qq && !MAP_PAIR.test(qq) ? qq : ''); return spot; }
    return mapSearch(q('q') || q('address') || q('daddr') || q('name') || '', link);
  }
  if (host === 'openstreetmap.org' || host.endsWith('.openstreetmap.org')) {
    return (q('mlat') && q('mlon') ? mapPoint(q('mlat'), q('mlon'), '', link) : null)
      || re(/map=\d+\/(-?\d{1,3}\.\d+)\/(-?\d{1,3}\.\d+)/, link) || mapSearch(q('query') || '', link);
  }
  if (host === 'waze.com' || host === 'ul.waze.com') {
    const to = q('to') && MAP_PAIR.exec(q('to').replace(/^ll\./, ''));
    return fromValues('ll') || (to ? mapPoint(to[1], to[2], '', link) : null) || mapSearch(q('q') || '', link);
  }
  if (host === 'bing.com' && path.startsWith('/maps')) {
    const spot = fromValues('cp', 'sp');
    if (spot) { spot.name = q('q') || ''; return spot; }
    return mapSearch(q('q') || q('where1') || '', link);
  }
  if (host.endsWith('here.com')) return fromValues('map') || re(/\/l\/(-?\d{1,3}\.\d+),(-?\d{1,3}\.\d+)/, path);
  if (host === 'osmand.net') {
    return (q('lat') && q('lon') ? mapPoint(q('lat'), q('lon'), '', link) : null) || re(/#\d+\/(-?\d{1,3}\.\d+)\/(-?\d{1,3}\.\d+)/, link);
  }
  return null;
}

/** The first map link in a message, or a message that is only coordinates ("48.8584, 2.2945"). */
function findMapLink(text) {
  for (const match of String(text || '').matchAll(MAP_TOKEN)) {
    let link = match[0].replace(/[.,!?;'"]+$/, '');
    // "(see https://…)" drops the closing bracket; geo:…(Label) keeps its own.
    while (link.endsWith(')') && (link.match(/\)/g) || []).length > (link.match(/\(/g) || []).length) link = link.slice(0, -1).replace(/[.,!?;]+$/, '');
    const spot = readMapLink(link);
    if (spot) return spot;
  }
  const whole = MAP_WHOLE.exec(String(text || ''));
  return whole ? mapPoint(whole[1], whole[2], '', String(text).trim()) : null;
}

function mapCoords(lat, lon) {
  const one = (value) => value.toFixed(6).replace(/0+$/, '').replace(/\.$/, '');
  return one(lat) + ',' + one(lon);
}

function mapEnc(text) { return encodeURIComponent(text).replace(/[!'()~]/g, (c) => '%' + c.charCodeAt(0).toString(16).toUpperCase()); }

/** The same place as a link for one maps app (an id from MAP_APPS). */
function mapLinkFor(spot, app) {
  const c = spot.lat !== null && spot.lon !== null ? mapCoords(spot.lat, spot.lon) : null;
  const name = spot.name || '';
  if (app === 'DEVICE') return c ? 'geo:' + c + '?q=' + mapEnc(c + (name ? '(' + name + ')' : '')) : 'geo:0,0?q=' + mapEnc(name);
  if (app === 'GOOGLE') return 'https://www.google.com/maps/search/?api=1&query=' + (c || mapEnc(name));
  if (app === 'APPLE') return c ? 'https://maps.apple.com/?ll=' + c + '&q=' + (name ? mapEnc(name) : c) : 'https://maps.apple.com/?q=' + mapEnc(name);
  if (app === 'OSM') {
    if (!c) return 'https://www.openstreetmap.org/search?query=' + mapEnc(name);
    const [a, b] = c.split(',');
    return 'https://www.openstreetmap.org/?mlat=' + a + '&mlon=' + b + '#map=17/' + a + '/' + b;
  }
  if (app === 'WAZE') return c ? 'https://waze.com/ul?ll=' + c + '&navigate=yes' : 'https://waze.com/ul?q=' + mapEnc(name);
  return '';
}

if (typeof module !== 'undefined') module.exports = {findMapLink, readMapLink, mapLinkFor, MAP_APPS, MAP_APP_PREFS};
