'use strict';
// Security and sign-in codes in texts ("Your verification code is 482913"): Copy code under the message and on
// this browser's notification. The same rules as the phone (OneTimeCode.kt).

const CODE_HINT = /\b(code|codes|otp|passcode|pass code|pin|verification|verify|verifying|one[- ]time|2fa|two[- ]factor|login|log in|log-in|sign[- ]in|signin|security|authenticat\w*|confirm\w*|token|password|código|codigo|code de|mot de passe)\b/i;
const CODE_DIGITS = /(?:(?<=\b[A-Z]-)|(?<![\d$€£¥.,:/#@\w-]))(\d{3}[ -]\d{3}|\d{4,8})(?![\d,%]|\.\d|:\d|\/\d|-\d|\w)/g;
const CODE_PROMO = /\b(promo|coupon|discount|voucher|gift ?card|referral|% off)\b/i;
const CODE_MIXED = /(?:code|is|:)\s*[:\-]?\s*([A-Z0-9]{6,8})\b/gi;

/** The code in [text], or '' when it doesn't look like a security or sign-in code. */
function findOneTimeCode(text) {
  if (!text || text.length > 600 || /^FM[12]:/.test(text)) return '';
  // Shop codes aren't security codes.
  if (CODE_PROMO.test(text)) return '';
  if (text.includes('://') && !CODE_HINT.test(text.replace(/\S+:\/\/\S+/g, ''))) return '';
  const hint = CODE_HINT.exec(text);
  if (!hint) return '';
  const found = [];
  for (const match of text.matchAll(CODE_DIGITS)) {
    const value = match[1];
    if (value.length === 4 && +value >= 1950 && +value <= 2100) continue;
    found.push({value, at: match.index});
  }
  for (const match of text.matchAll(CODE_MIXED)) {
    const value = match[1];
    if (/\d/.test(value) && /[A-Za-z]/.test(value) && value === value.toUpperCase()) found.push({value, at: match.index + match[0].indexOf(value)});
  }
  if (!found.length) return '';
  found.sort((a, b) => Math.abs(a.at - hint.index) - Math.abs(b.at - hint.index));
  return found[0].value.replace(/[ -]/g, '');
}

async function copyOneTimeCode(code) {
  try {
    await navigator.clipboard.writeText(code);
    if (typeof say === 'function') say('Code copied.');
  } catch (error) {
    // The browser wouldn't copy without a click here: the code shows, ready to select.
    if (typeof say === 'function') say('Your code is ' + code + '. Select it to copy.', true);
  }
}

/** "Copy code · 482913" under a received message with a code in it. */
function copyCodeChip(message, bubble) {
  if (message.type !== 1 || message.attachment) return false;
  const code = findOneTimeCode(message.body || '');
  if (!code) return false;
  const chip = element('button', 'Copy code · ' + code, 'meeting-chip copy-code-chip');
  chip.type = 'button';
  chip.setAttribute('aria-label', 'Copy the code ' + code.split('').join(' '));
  chip.addEventListener('click', (event) => { event.stopPropagation(); copyOneTimeCode(code); });
  bubble.append(chip);
  return true;
}

if (typeof module !== 'undefined') module.exports = {findOneTimeCode};
