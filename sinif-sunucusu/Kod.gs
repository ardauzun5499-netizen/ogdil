/**
 * ÖGDİL SINIF SUNUCUSU (Google Apps Script)
 * Öğrencilerin ilerlemesi bu Google E-Tablosuna yazılır; öğretmen paneli buradan kendiliğinden dolar.
 * Aşağıdaki öğretmen şifresini öğrencilerle paylaşmayın (en az 8 karakter).
 */
const OGRETMEN_SIFRESI = 'BURAYA-SIFRENIZI-YAZIN';

/* ---- Buradan aşağısını değiştirmeyin ---- */
const SAYFA = 'Ogdil', BAS = ['id', 'Ad', 'Şube', 'Son giriş', 'Sürüm', 'Giriş kodu', 'Silindi', 'Kayıt (elle değiştirmeyin)'];
const PARCA = 45000, EN_COK = 400000, OGT_ALAN = ['not', 'don', 'onay', 'sozO', 'gdO'], HARF = 'ABCDEFGHJKLMNPRSTUVYZ23456789';

function doGet() { return cikti_({ ok: 1, ad: 'Ögdil sınıf sunucusu çalışıyor.' }); }

function doPost(e) {
  let kilit = null;
  try {
    const m = JSON.parse(e.postData.contents);
    kilit = LockService.getScriptLock(); kilit.waitLock(25000);
    return cikti_(isle_(m));
  } catch (x) { return cikti_({ hata: 'sunucu', m: String(x && x.message || x) }); }
  finally { try { if (kilit) kilit.releaseLock(); } catch (x) {} }
}
function cikti_(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }

function isle_(m) {
  if (!m || typeof m !== 'object') return { hata: 'istek' };
  if (m.op === 'l') return ogretmen_(m);
  if (bekle_('k')) return { hata: 'bekle' };
  if (String(m.k || '') !== sinifKodu_()) { yanlis_('k', 60); return { hata: 'kod' }; }
  if (m.op === 'o') return ogrenci_(m);
  if (m.op === 'g') return kodla_(m);
  return { hata: 'istek' };
}

/* Öğrencinin cihazı: yalnızca kendi kaydını, kendi gizli koduyla yazar ve okur. */
function ogrenci_(m) {
  const t = tablo_(), r = {};
  (Array.isArray(m.l) ? m.l : []).slice(0, 40).forEach(function (x) {
    if (!x || !idOk_(x.id) || !kodOk_(x.a)) return;
    const s = t.bul(x.id);
    if (s && s.sil) { r[x.id] = { sil: 1 }; return; }
    if (s && s.kod !== x.a) { r[x.id] = { hata: 'yetki' }; return; }
    if (!s) {
      if (!nesne_(x.v)) { r[x.id] = { yok: 1 }; return; }
      if (t.kodVar(x.a)) { r[x.id] = { hata: 'yetki' }; return; }
      const v = kopya_(x.v); OGT_ALAN.forEach(function (k) { delete v[k]; });
      r[x.id] = t.yaz(null, x.id, x.a, v, 1); return;
    }
    if (nesne_(x.v) && Number(x.ver) === s.ver) {
      /* Not, dönüt, sertifika onayı gibi öğretmene ait alanları öğrenci değiştiremez. */
      const v = kopya_(x.v), eski = t.oku(s);
      OGT_ALAN.forEach(function (k) { if (eski[k] === undefined) delete v[k]; else v[k] = eski[k]; });
      r[x.id] = t.yaz(s, x.id, s.kod, v, s.ver + 1);
    } else r[x.id] = Number(x.ver) === s.ver ? { ver: s.ver } : { ver: s.ver, v: t.oku(s) };
  });
  const c = { ok: 1, r: r }, sn = sinif_();
  if (Number(m.sv) !== sn.ver) c.s = sn;
  return c;
}

/* Öğrenci başka bir cihazda giriş koduyla kaldığı yerden devam eder. */
function kodla_(m) {
  if (bekle_('g')) return { hata: 'bekle' };
  const t = tablo_(), s = kodOk_(m.a) ? t.kodla(m.a) : null;
  if (!s || s.sil) { yanlis_('g', 30); return { hata: 'giris' }; }
  return { ok: 1, id: s.id, ver: s.ver, v: t.oku(s), s: sinif_() };
}

function ogretmen_(m) {
  if (OGRETMEN_SIFRESI === 'BURAYA-SIFRENIZI-YAZIN' || OGRETMEN_SIFRESI.length < 8) return { hata: 'sifresiz' };
  if (bekle_('p')) return { hata: 'bekle' };
  if (String(m.p || '') !== OGRETMEN_SIFRESI) { yanlis_('p', 10); return { hata: 'sifre' }; }
  const t = tablo_(), c = { ok: 1, k: sinifKodu_(), r: {}, a: {}, sil: [] }, vers = nesne_(m.vers) ? m.vers : {}, yazilan = {};
  (Array.isArray(m.x) ? m.x : []).slice(0, 100).forEach(function (id) { const s = idOk_(id) && t.bul(id); if (s && !s.sil) t.sil(s); });
  (Array.isArray(m.w) ? m.w : []).slice(0, 100).forEach(function (x) {
    if (!x || !idOk_(x.id) || !nesne_(x.v)) return;
    const s = t.bul(x.id); if (s && s.sil) return;
    if (!s) { const a = kodOk_(x.a) && !t.kodVar(x.a) ? x.a : t.yeniKod(); yazilan[x.id] = t.yaz(null, x.id, a, kopya_(x.v), 1).ver; }
    else if (Number(x.ver) === s.ver) yazilan[x.id] = t.yaz(s, x.id, s.kod, kopya_(x.v), s.ver + 1).ver;
  });
  t.hepsi().forEach(function (s) {
    if (s.sil) { c.sil.push(s.id); return; }
    c.a[s.id] = s.kod;
    if (yazilan[s.id]) c.r[s.id] = { ver: s.ver, yaz: 1 };
    else if (Number(vers[s.id]) !== s.ver) c.r[s.id] = { ver: s.ver, v: t.oku(s) };
  });
  let sn = sinif_();
  if (nesne_(m.s) && Number(m.s.ver) === sn.ver) { sn = { ver: sn.ver + 1, v: m.s.v }; sinifYaz_(sn); c.s = { ver: sn.ver, yaz: 1 }; }
  else if (Number(m.sv) !== sn.ver) c.s = sn;
  return c;
}

/* ---- Tablo ---- */
function tablo_() {
  const d = SpreadsheetApp.getActiveSpreadsheet();
  let sh = d.getSheetByName(SAYFA);
  if (!sh) { sh = d.insertSheet(SAYFA); sh.getRange(1, 1, 1, BAS.length).setValues([BAS]); sh.setFrozenRows(1); }
  const n = sh.getLastRow() - 1, ust = n > 0 ? sh.getRange(2, 1, n, 7).getValues() : [];
  const l = ust.map(function (x, i) { return { sira: i + 2, id: String(x[0]), ver: Number(x[4]) || 0, kod: String(x[5]), sil: !!x[6] }; }).filter(function (s) { return s.id; });
  let son = Math.max(1, sh.getLastRow());
  const T = {
    hepsi: function () { return l; },
    bul: function (id) { return l.filter(function (s) { return s.id === id; })[0] || null; },
    kodla: function (a) { return l.filter(function (s) { return s.kod === a; })[0] || null; },
    kodVar: function (a) { return !!T.kodla(a); },
    yeniKod: function () { let a; do { a = rastgele_(10); } while (T.kodVar(a)); return a; },
    oku: function (s) {
      const g = sh.getLastColumn() - 7; if (g < 1) return {};
      const p = sh.getRange(s.sira, 8, 1, g).getValues()[0].map(String).filter(function (x) { return x; }).map(function (x) { return x.slice(1); }).join('');
      return p ? JSON.parse(p) : {};
    },
    yaz: function (s, id, kod, v, ver) {
      v.id = id; const j = JSON.stringify(v); if (j.length > EN_COK) return { hata: 'buyuk' };
      const p = []; for (let i = 0; i < j.length; i += PARCA) p.push('~' + j.slice(i, i + PARCA));
      if (!s) { s = { sira: ++son, id: id, kod: kod, sil: false }; l.push(s); }
      s.ver = ver;
      const eski = Math.max(0, sh.getLastColumn() - 7), gen = Math.max(eski, p.length); while (p.length < gen) p.push('');
      sh.getRange(s.sira, 1, 1, 7 + gen).setValues([[id, yazi_(v.ad), yazi_(v.sinif), v.t ? new Date(Number(v.t)) : '', ver, kod, ''].concat(p)]);
      return { ver: ver };
    },
    sil: function (s) {
      const g = Math.max(0, sh.getLastColumn() - 7), bos = []; while (bos.length < g) bos.push('');
      s.sil = true; s.ver++; sh.getRange(s.sira, 1, 1, 7 + g).setValues([[s.id, '', '', '', s.ver, s.kod, 1].concat(bos)]);
    }
  };
  return T;
}
/* Sınıf ortak verisi (ödev, kelime havuzu, akran cümleleri…) ayrı bir sayfada durur. */
function sinif_() {
  const sh = SpreadsheetApp.getActiveSpreadsheet().getSheetByName(SAYFA + '-sinif'); if (!sh) return { ver: 0, v: null };
  const n = Math.max(1, sh.getLastColumn()), x = sh.getRange(1, 1, 1, n).getValues()[0].map(String);
  const j = x.slice(1).filter(function (y) { return y; }).map(function (y) { return y.slice(1); }).join('');
  return { ver: Number(x[0]) || 0, v: j ? JSON.parse(j) : null };
}
function sinifYaz_(sn) {
  const d = SpreadsheetApp.getActiveSpreadsheet(), sh = d.getSheetByName(SAYFA + '-sinif') || d.insertSheet(SAYFA + '-sinif');
  const j = JSON.stringify(sn.v), p = [sn.ver]; if (j.length > EN_COK) throw new Error('Sınıf verisi çok büyük.');
  for (let i = 0; i < j.length; i += PARCA) p.push('~' + j.slice(i, i + PARCA));
  const g = Math.max(sh.getLastColumn(), p.length); while (p.length < g) p.push('');
  sh.getRange(1, 1, 1, g).setValues([p]);
}

/* ---- Yardımcılar ---- */
function sinifKodu_() { const p = PropertiesService.getScriptProperties(); let k = p.getProperty('SINIF'); if (!k) { k = rastgele_(8); p.setProperty('SINIF', k); } return k; }
function rastgele_(n) { const u = (Utilities.getUuid() + Utilities.getUuid()).replace(/-/g, ''); let s = ''; for (let i = 0; i < n; i++) s += HARF[parseInt(u.substr(i * 4, 4), 16) % HARF.length]; return s; }
function bekle_(t) { return Number(CacheService.getScriptCache().get('yanlis-' + t) || 0) < 0; }
function yanlis_(t, sinir) { const c = CacheService.getScriptCache(), n = Number(c.get('yanlis-' + t) || 0) + 1; c.put('yanlis-' + t, String(n >= sinir ? -1 : n), 600); }
function idOk_(id) { return typeof id === 'string' && /^[A-Za-z][A-Za-z0-9_-]{1,39}$/.test(id) && !(id in {}); }
function kodOk_(a) { return typeof a === 'string' && /^[A-Z2-9]{10}$/.test(a); }
function nesne_(v) { return !!v && typeof v === 'object' && !Array.isArray(v); }
function kopya_(v) { return JSON.parse(JSON.stringify(v)); }
function yazi_(s) { s = String(s == null ? '' : s).slice(0, 60); return /^[=+\-@']/.test(s) ? "'" + s : s; }
