import { commonPlayerSpellings, nameParts } from './spellings.js';

const initialSounds = '에이 비 시 디 이 에프 지 에이치 아이 제이 케이 엘 엠 엔 오 피 큐 알 에스 티 유 브이 더블유 엑스 와이 지'.split(' ');
const onsets = 'ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ';
const vowels = 'ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ';
const endings = ' ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ';

// An onset, a syllable when it has no following vowel, and an optional final consonant.
const consonant = {
  b: ['ㅂ', '브'], c: ['ㅋ', '크', 'ㄱ'], d: ['ㄷ', '드'],
  f: ['ㅍ', '프'], g: ['ㄱ', '그'], h: ['ㅎ', '흐'], j: ['ㅈ', '지'],
  k: ['ㅋ', '크', 'ㄱ'], l: ['ㄹ', '르', 'ㄹ'], m: ['ㅁ', '므', 'ㅁ'],
  n: ['ㄴ', '느', 'ㄴ'], p: ['ㅍ', '프', 'ㅂ'], q: ['ㅋ', '크'],
  r: ['ㄹ', '르'], s: ['ㅅ', '스'], t: ['ㅌ', '트'], v: ['ㅂ', '브'],
  w: ['ㅇ', '우'], x: ['ㅅ', '엑스'], z: ['ㅈ', '즈'],
  ch: ['ㅊ', '치'], sh: ['ㅅ', '시'], th: ['ㅅ', '스'],
  ng: ['ㅇ', '응', 'ㅇ'], ph: ['ㅍ', '프'], qu: ['ㅋ', '쿠'],
};

// The first character is the vowel in a Hangul syllable. The optional second character completes a diphthong.
const vowel = {
  a: 'ㅐ', e: 'ㅔ', i: 'ㅣ', o: 'ㅗ', u: 'ㅓ', y: 'ㅣ',
  ai: 'ㅔ이', ay: 'ㅔ이', au: 'ㅗ', aw: 'ㅗ', ea: 'ㅣ', ee: 'ㅣ',
  ei: 'ㅔ이', eigh: 'ㅔ이', ew: 'ㅠ', ey: 'ㅣ', ie: 'ㅣ', igh: 'ㅏ이',
  oa: 'ㅗ', oi: 'ㅗ이', oo: 'ㅜ', ou: 'ㅏ우', ow: 'ㅏ우', oy: 'ㅗ이',
  ar: 'ㅏ', er: 'ㅓ', ir: 'ㅓ', or: 'ㅗ', ur: 'ㅓ',
};

const longVowel = { a: 'ㅔ이', e: 'ㅣ', i: 'ㅏ이', o: 'ㅗ', u: 'ㅠ' };
const tokenPattern = /eigh|igh|ai|ay|au|aw|ea|ee|ei|ew|ey|ie|oa|oi|oo|ou|ow|oy|ar|er|ir|or|ur|ch|sh|th|ng|ph|qu|ck|([bdfgklmnprstvwz])\1|[a-z]/g;

function textOf(player) {
  const name = typeof player === 'string' ? player : player?.name ?? player?.playerName;
  return typeof name === 'string' ? name : '';
}

function plainText(text) {
  return text.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').normalize('NFC')
    .replace(/[øłßæœđðþ]/g, char => ({ ø: 'o', ł: 'l', ß: 'ss', æ: 'ae', œ: 'oe', đ: 'd', ð: 'd', þ: 'th' })[char]);
}

function lookupKey(text) {
  return plainText(text).replace(/['’.]/g, '').replace(/[^\p{L}\p{N}]+/gu, ' ').trim();
}

function syllable(onset, nucleus, ending = ' ') {
  return String.fromCharCode(0xAC00 + (onsets.indexOf(onset) * 21 + vowels.indexOf(nucleus)) * 28 + endings.indexOf(ending));
}

function sounds(word) {
  const silentE = /[aeiou][^aeiouy]e$/.test(word);
  const stem = silentE ? word.slice(0, -1) : word;
  return Array.from(stem.matchAll(tokenPattern), token => {
    const [part, repeated] = token;
    const next = stem[token.index + part.length];
    if (silentE && token.index === stem.length - 2 && longVowel[part]) return { vowel: longVowel[part] };
    // The r belongs to the vowel only at the end of a syllable, as in «Carter».
    if (vowel[part] && !(part.endsWith('r') && /[aeiouy]/.test(next ?? ''))) return { vowel: vowel[part] };
    if (vowel[part]) return [{ vowel: vowel[part[0]] }, { consonant: consonant.r }];
    const key = part === 'ck' ? 'k' : repeated || part;
    return { consonant: consonant[key === 'c' && /[eiy]/.test(next ?? '') ? 's' : key] };
  }).flat();
}

function transliterate(word) {
  const segments = sounds(word);
  let output = '';
  let i = 0;
  while (i < segments.length) {
    let onset = 'ㅇ';
    if (!segments[i].vowel) {
      if (!segments[i + 1]?.vowel) {
        output += segments[i++].consonant[1];
        continue;
      }
      onset = segments[i++].consonant[0];
    }
    const [nucleus, diphthong] = segments[i++].vowel;
    const tail = segments[i]?.consonant?.[2];
    const useTail = tail && !diphthong && !segments[i + 1]?.vowel;
    output += syllable(onset, nucleus, useTail ? tail : ' ') + (diphthong || '');
    if (useTail) i++;
  }
  return output;
}

function translatePart(part) {
  const key = plainText(part).replace(/['’.]/g, '');
  if (Object.hasOwn(nameParts, key)) return nameParts[key];
  if (/^([A-Z]\.?){1,3}$/.test(part)) {
    return Array.from(part.replace(/\./g, ''), letter => initialSounds[letter.charCodeAt(0) - 65]).join('');
  }
  if (!/^[a-z]+$/.test(key)) return part;
  if (key.length > 4 && key.endsWith('ic')) return transliterate(key.slice(0, -2)) + '이치';
  if (key.length > 4 && key.endsWith('son')) return transliterate(key.slice(0, -3)) + '슨';
  return transliterate(key);
}

// Localized names are display fields derived from the existing player name.
// The catalog and existing saves do not have to be downloaded or changed.
const cached = new Map();
export function koreanName(player) {
  const english = textOf(player);
  if (!english || /[가-힣]/.test(english)) return '';
  if (!cached.has(english)) {
    const key = lookupKey(english);
    const korean = Object.hasOwn(commonPlayerSpellings, key) ? commonPlayerSpellings[key]
      : english.trim().split(/[\s-]+/).map(translatePart).join(' ');
    cached.set(english, korean);
  }
  return cached.get(english);
}

export function playerName(player) {
  const original = textOf(player);
  const korean = koreanName(original);
  return korean && korean !== original ? `${original} (${korean})` : original;
}

export function matchesPlayerName(player, query = '') {
  const phrase = lookupKey(String(query)).replace(/ /g, '');
  if (!phrase) return true;
  return [textOf(player), koreanName(player)]
    .some(name => lookupKey(name).replace(/ /g, '').includes(phrase));
}

export const matchesName = matchesPlayerName;
