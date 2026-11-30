'use strict';
// Remove tracking from links (Settings → Privacy and security, off by default): links in messages you send lose the
// parameters that only exist to track who clicked, like utm_source or fbclid. The same rules as the phone
// (LinkCleaner.kt); both are checked against app/src/test/resources/link-clean-vectors.json.
const LINK_NAMES = new Set(['fbclid', 'gclid', 'gclsrc', 'dclid', 'gbraid', 'wbraid', 'msclkid', 'mc_cid', 'mc_eid', 'igshid', 'igsh',
  'yclid', 'twclid', 'ttclid', 'li_fat_id', '_hsenc', '_hsmi', 'mkt_tok', 'oly_enc_id', 'oly_anon_id', 'vero_id',
  'vero_conv', 'rb_clickid', 'scid', 'srsltid', '_ga', '_gl', 'wickedid', 's_cid', 'ef_id', 'epik', 'spm']);
const LINK_PREFIXES = ['utm_', 'pk_', 'mtm_', 'hsa_', '__hs', 'ga_'];
const LINK_BY_SITE = {
  'youtube.com': ['si', 'feature', 'pp'], 'youtu.be': ['si', 'feature'],
  'open.spotify.com': ['si', 'context'], 'x.com': ['s', 't', 'ref_src'], 'twitter.com': ['s', 't', 'ref_src'],
  'instagram.com': ['igsh', 'img_index'], 'amazon.com': ['ref', 'ref_', 'pd_rd_r', 'pd_rd_w', 'pd_rd_wg', 'pf_rd_p', 'pf_rd_r', 'content-id'],
  'reddit.com': ['share_id', 'utm_name', 'rdt'], 'tiktok.com': ['_r', '_t', 'is_from_webapp', 'sender_device'],
  'linkedin.com': ['trk', 'trackingid', 'lipi'],
};

function cleanLink(link) {
  const hashAt = link.indexOf('#');
  const beforeHash = hashAt >= 0 ? link.slice(0, hashAt) : link;
  const hash = hashAt >= 0 ? link.slice(hashAt) : '';
  const queryAt = beforeHash.indexOf('?');
  if (queryAt < 0) return link;
  const base = beforeHash.slice(0, queryAt);
  const host = base.replace(/^[a-z]+:\/\//i, '').split('/')[0].split(':')[0].toLowerCase().replace(/^www\./, '').replace(/^m\./, '');
  const domain = Object.keys(LINK_BY_SITE).find((name) => host === name || host.endsWith('.' + name));
  const site = domain ? LINK_BY_SITE[domain].map((name) => name.toLowerCase()) : [];
  const kept = beforeHash.slice(queryAt + 1).split('&').filter((part) => {
    if (!part) return false;
    const name = part.split('=')[0].toLowerCase();
    return !LINK_NAMES.has(name) && !LINK_PREFIXES.some((prefix) => name.startsWith(prefix)) && !site.includes(name);
  });
  return base + (kept.length ? '?' + kept.join('&') : '') + hash;
}

function cleanLinks(text) {
  return String(text).replace(/https?:\/\/[^\s<>"']+/gi, (raw) => {
    const trail = raw.match(/[.,;:!?)]*$/)[0];
    return cleanLink(raw.slice(0, raw.length - trail.length)) + trail;
  });
}

if (typeof module !== 'undefined') module.exports = {cleanLink, cleanLinks};
