/* Number/date formatting. Money values arrive as decimal strings and are
 * displayed with exactly the digits they carry — no rounding — so small
 * residues stay visible and traceable. Values that only exist as JS numbers
 * fall back to a 2-decimal format. */
const Fmt = (() => {
  const fmt2 = new Intl.NumberFormat('zh-CN', {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  });

  function pad(n) { return String(n).padStart(2, '0'); }

  function num(value) {
    if (value === null || value === undefined || value === '') return null;
    const n = Number(value);
    return Number.isFinite(n) ? n : null;
  }

  /* Exact decimal rendering of a plain decimal string: keeps every
   * significant digit, adds thousands separators, adds no digits and drops
   * trailing fraction zeros (598.70 -> 598.7, 3160.00 -> 3,160). */
  function exact(value) {
    if (value === null || value === undefined || value === '') return null;
    const s = String(value);
    if (!/^-?\d+(\.\d+)?$/.test(s)) return null;
    const neg = s[0] === '-';
    const body = neg ? s.slice(1) : s;
    const dot = body.indexOf('.');
    const int = dot === -1 ? body : body.slice(0, dot);
    const frac = dot === -1 ? '' : body.slice(dot + 1).replace(/0+$/, '');
    const isZero = /^0*$/.test(int) && frac === '';
    return (neg && !isZero ? '-' : '') +
      int.replace(/\B(?=(\d{3})+(?!\d))/g, ',') +
      (frac === '' ? '' : '.' + frac);
  }

  function cny(value) {
    const t = exact(value);
    if (t !== null) return '¥' + t;
    const n = num(value);
    return n === null ? '--' : '¥' + fmt2.format(n);
  }

  /* Like cny but always at least two fraction digits (overview amounts). */
  function cny2(value) {
    const t = pad2(value);
    return t === null ? '--' : '¥' + t;
  }

  /* Compact CNY amount for chart annotations: 亿 / 万 units keep labels short. */
  function cnyCompact(value) {
    const n = num(value);
    if (n === null) return '--';
    const sign = n < 0 ? '-' : '';
    const abs = Math.abs(n);
    let body;
    if (abs >= 1e8) body = trimZeros((abs / 1e8).toFixed(2)) + '亿';
    else if (abs >= 1e4) body = trimZeros((abs / 1e4).toFixed(1)) + '万';
    else body = Math.round(abs).toLocaleString('zh-CN');
    return sign + '¥' + body;
  }

  function trimZeros(s) {
    return s.replace(/(\.\d*?)0+$/, '$1').replace(/\.$/, '');
  }

  /* Pads a decimal value to at least two fraction digits, keeping any extra
   * precision untouched (no rounding); mirrors the app's amount display. JS
   * numbers are always rounded to two decimals: their string form may carry
   * float residues (10348153.840000002) that must not surface. */
  function pad2(value) {
    if (value === null || value === undefined || value === '') return null;
    if (typeof value === 'number') {
      return Number.isFinite(value) ? fmt2.format(value) : null;
    }
    const parts = decParts(String(value));
    if (parts === null) {
      const n = num(value);
      return n === null ? null : fmt2.format(n);
    }
    // Trailing zeros carry no information; pad what remains back to two
    // digits, and keep longer residues untouched.
    const frac = parts.frac.replace(/0+$/, '').padEnd(2, '0');
    const body = parts.int.replace(/\B(?=(\d{3})+(?!\d))/g, ',') + '.' + frac;
    const isZero = /^0*$/.test(parts.int) && /^0*$/.test(parts.frac);
    return (parts.neg && !isZero ? '-' : '') + body;
  }

  /* ---- Exact decimal arithmetic on decimal strings (BigInt based) ---- */

  function decParts(value) {
    const s = String(value);
    if (!/^-?\d+(\.\d+)?$/.test(s)) return null;
    const neg = s[0] === '-';
    const body = neg ? s.slice(1) : s;
    const dot = body.indexOf('.');
    return {
      neg: neg,
      int: dot === -1 ? body : body.slice(0, dot),
      frac: dot === -1 ? '' : body.slice(dot + 1),
    };
  }

  function scaledBigInt(parts, scale) {
    const raw = BigInt((parts.int + parts.frac.padEnd(scale, '0')) || '0');
    return parts.neg ? -raw : raw;
  }

  function formatScaled(value, scale) {
    const neg = value < 0n;
    let body = (neg ? -value : value).toString().padStart(scale + 1, '0');
    if (scale > 0) {
      body = body.slice(0, -scale) + '.' + body.slice(-scale);
      body = body.replace(/0+$/, '').replace(/\.$/, '');
    }
    return (neg && /[1-9]/.test(body) ? '-' : '') + body;
  }

  /* Exact product of two decimal strings, e.g. mul('150', '650.71'). */
  function mul(a, b) {
    const pa = decParts(a);
    const pb = decParts(b);
    if (pa === null || pb === null) return null;
    const scale = pa.frac.length + pb.frac.length;
    const product = scaledBigInt(pa, pa.frac.length) * scaledBigInt(pb, pb.frac.length);
    return formatScaled(product, scale);
  }

  /* Exact sum of two decimal strings. */
  function add(a, b) {
    const pa = decParts(a);
    const pb = decParts(b);
    if (pa === null || pb === null) return null;
    const scale = Math.max(pa.frac.length, pb.frac.length);
    return formatScaled(scaledBigInt(pa, scale) + scaledBigInt(pb, scale), scale);
  }

  /* Exact sum of a list of decimal strings. */
  function sum(values) {
    return values.reduce(function (acc, v) {
      const added = add(acc, v);
      return added === null ? acc : added;
    }, '0');
  }

  /* Rounds a decimal string to a money amount: 2 decimals, half away from zero. */
  function money(value) {
    const parts = decParts(value);
    if (parts === null) return null;
    const scale = parts.frac.length;
    const raw = BigInt((parts.int + parts.frac) || '0') * (parts.neg ? -1n : 1n);
    let rounded;
    if (scale <= 2) {
      rounded = raw * (10n ** BigInt(2 - scale));
    } else {
      const div = 10n ** BigInt(scale - 2);
      const abs = raw < 0n ? -raw : raw;
      const q = abs / div;
      const r = abs % div;
      rounded = (r * 2n >= div ? q + 1n : q) * (raw < 0n ? -1n : 1n);
    }
    return formatScaled(rounded, 2);
  }

  function percent(fraction, digits = 1) {
    const n = num(fraction);
    if (n === null) return '--';
    return (n * 100).toFixed(digits) + '%';
  }

  function pctPoints(value, digits = 1) {
    const n = num(value);
    if (n === null) return '--';
    return n.toFixed(digits) + '%';
  }

  function quantity(value) {
    const t = exact(value);
    if (t !== null) return t;
    const n = num(value);
    return n === null ? '--' : fmt2.format(n);
  }

  function native(value, currency) {
    const t = exact(value);
    if (t !== null) {
      const prefix = currency === 'USD' ? '$' : currency === 'HKD' ? 'HK$' : '¥';
      return prefix + t;
    }
    const n = num(value);
    if (n === null) return '--';
    const prefix = currency === 'USD' ? '$' : currency === 'HKD' ? 'HK$' : '¥';
    return prefix + fmt2.format(n);
  }

  /* Like native but always at least two fraction digits. */
  function native2(value, currency) {
    const t = pad2(value);
    if (t === null) return '--';
    const prefix = currency === 'USD' ? '$' : currency === 'HKD' ? 'HK$' : '¥';
    return prefix + t;
  }

  /* Quantities with at least two fraction digits. */
  function quantity2(value) {
    const t = pad2(value);
    return t === null ? '--' : t;
  }

  function bytes(value) {
    const n = num(value);
    if (n === null) return '--';
    const units = ['B', 'KB', 'MB', 'GB'];
    let i = 0;
    let v = n;
    while (v >= 1024 && i < units.length - 1) {
      v /= 1024;
      i += 1;
    }
    return v.toFixed(i === 0 ? 0 : 1) + ' ' + units[i];
  }

  function signedNative(value, currency) {
    const n = num(value);
    if (n === null) return '--';
    return (n < 0 ? '-' : '+') + native(Math.abs(n), currency);
  }

  function datePart(value) {
    if (!value) return '';
    return String(value).replace('T', ' ').slice(0, 10);
  }

  function timePart(value) {
    if (!value) return '';
    const s = String(value).replace('T', ' ');
    return s.length >= 16 ? s.slice(11, 16) : '';
  }

  function timestamp(value) {
    if (!value) return 0;
    const t = Date.parse(String(value).replace(' ', 'T'));
    return Number.isFinite(t) ? t : 0;
  }

  function nowLocal() {
    const d = new Date();
    return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) +
      ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes());
  }

  function datetimeLocal(value) {
    if (!value) return nowLocal().replace(' ', 'T');
    const s = String(value).replace(' ', 'T');
    return s.length >= 16 ? s.slice(0, 16) : s;
  }

  function dateLabel(value) {
    const date = datePart(value);
    const today = new Date();
    const todayStr = today.getFullYear() + '-' + pad(today.getMonth() + 1) + '-' + pad(today.getDate());
    const y = new Date(today);
    y.setDate(today.getDate() - 1);
    const yesterdayStr = y.getFullYear() + '-' + pad(y.getMonth() + 1) + '-' + pad(y.getDate());
    const parts = date.split('-');
    const m = Number(parts[1]);
    const d = Number(parts[2]);
    if (date === todayStr) return '今天 ' + m + '月' + d + '日';
    if (date === yesterdayStr) return '昨天 ' + m + '月' + d + '日';
    return date;
  }

  return {
    num, cny, cny2, cnyCompact, percent, pctPoints, quantity, quantity2,
    native, native2, signedNative, mul, add, sum, money, bytes, datePart, timePart,
    timestamp, nowLocal, datetimeLocal, dateLabel,
  };
})();
