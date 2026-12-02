'use strict';
// How hard a password would be to guess, for the meter under backup and sign-in passwords (PasswordStrength.kt on
// the phone has the same rules; both read app/src/test/resources/password-strength.json).

const STRENGTH_WORDS = ['Very weak', 'Weak', 'Fair', 'Strong', 'Very strong'];
const STRENGTH_COMMON = new Set(['password', 'passw0rd', 'qwerty', 'qwertyuiop', 'letmein', 'iloveyou', 'admin', 'welcome', 'monkey',
  'dragon', 'football', 'baseball', 'sunshine', 'princess', 'master', 'shadow', 'superman', 'trustno1', 'abc123', '123456',
  '12345678', '123456789', '1234567890', '111111', '000000', '654321', 'fluidmessages', 'secret', 'login', 'starwars']);

/** Estimated bits of guessing work. */
function passwordBits(password) {
  if (!password) return 0;
  const points = Array.from(password, (c) => c.codePointAt(0));
  let pool = 0;
  if (points.some((c) => c >= 97 && c <= 122)) pool += 26;
  if (points.some((c) => c >= 65 && c <= 90)) pool += 26;
  if (points.some((c) => c >= 48 && c <= 57)) pool += 10;
  if (points.some((c) => c >= 0x20 && c <= 0x7e && !/[A-Za-z0-9]/.test(String.fromCodePoint(c)))) pool += 33;
  if (points.some((c) => c > 0x7e)) pool += 100;
  // Repeats and runs of three or more add little: count them as one character.
  let length = 0;
  let index = 0;
  while (index < points.length) {
    let end = index + 1;
    const step = end < points.length ? points[end] - points[index] : 0;
    if (step >= -1 && step <= 1) while (end < points.length && points[end] - points[end - 1] === step) end++;
    if (end - index >= 3) length += 1;
    else { end = index + 1; length += 1; }
    index = end;
  }
  const total = length * Math.log2(pool);
  const lower = password.toLowerCase();
  const plain = lower.replace(/[0-9!]+$/, '');
  return STRENGTH_COMMON.has(lower) || STRENGTH_COMMON.has(plain) ? Math.min(total, 10) : total;
}

/** 0 (very weak) to 4 (very strong). */
function passwordScore(password) {
  const bits = passwordBits(password);
  return bits < 28 ? 0 : bits < 36 ? 1 : bits < 60 ? 2 : bits < 80 ? 3 : 4;
}

/** A meter and its words that follow a password input as it's typed. */
function strengthMeter(input) {
  const wrap = document.createElement('div');
  wrap.className = 'strength';
  const meter = Object.assign(document.createElement('meter'), {min: 0, max: 4, low: 1.5, high: 2.5, optimum: 4, value: 0});
  const words = document.createElement('small');
  words.setAttribute('aria-live', 'polite');
  const update = () => {
    const score = passwordScore(input.value);
    meter.value = input.value ? score + 0.001 : 0;
    words.textContent = input.value ? 'Strength: ' + STRENGTH_WORDS[score] + (score < 3 ? ' · a few unrelated words make it much harder to guess' : '') : '';
  };
  input.addEventListener('input', update);
  wrap.append(meter, words);
  update();
  return wrap;
}

if (typeof module !== 'undefined') module.exports = {passwordBits, passwordScore, STRENGTH_WORDS};
