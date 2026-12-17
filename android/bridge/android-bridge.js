/* Ögdil Android köprüsü.
   Android WebView'da Web Speech API yok. Bu dosya, uygulamanın zaten desteklediği
   window.claude.use('tts' | 'dictation' | 'downloads') arayüzünü telefonun kendi
   sesli okuma, ses tanıma ve dosya kaydetme özellikleriyle sağlar.
   Diğer yetenekler (db, user, sample) null döner; uygulama bunları yerel kayıtla
   ve "yapay zekâ bu görünümde kapalı" mesajıyla karşılar. */
(function () {
  var A = window.OgdilAndroid;
  if (!A) return;

  var seq = 0;
  var speaking = {};          // id -> {res, rate}
  var posCb = null;
  var partialCb = null, finalCb = null, startWait = null;

  window.__ogdil = function (ev, id, arg) {
    if (ev === 'done') {
      var s = speaking[id];
      if (s) { delete speaking[id]; s.res(); }
    } else if (ev === 'pos') {
      var p = speaking[id];
      // Uygulama konumu milisaniye bekliyor ve kelimeyi ms*hız/75 ile buluyor;
      // telefon ise karakter konumunu veriyor, bu yüzden tersine çeviriyoruz.
      if (p && posCb) posCb({ ms: (+arg || 0) * 75 / (p.rate || 1) });
    } else if (ev === 'lstart') {
      if (startWait) { startWait.res(); startWait = null; }
    } else if (ev === 'lerr') {
      if (startWait) { startWait.rej({ code: String(arg || 'hata') }); startWait = null; }
      else if (finalCb) finalCb({ text: '' });
    } else if (ev === 'lpart') {
      if (partialCb) partialCb({ text: String(arg || '') });
    } else if (ev === 'lfinal') {
      if (startWait) { startWait.res(); startWait = null; }
      if (finalCb) finalCb({ text: String(arg || '') });
      saatSonuc(String(arg || ''));
    } else if (ev === 'esit') {
      // Lenovo–telefon eşitlemesi: index.html decrypts the message and returns the encrypted answer ('' = refused).
      Promise.resolve().then(function () { return window.ogdilEsitGel ? window.ogdilEsitGel(String(arg || '')) : ''; })
        .then(function (y) { A.esitYanit(id, String(y || '')); }, function () { A.esitYanit(id, ''); });
    } else if (ev === 'a11y') {
      // TalkBack was turned on or off: the page re-checks its "görme desteği" mode.
      try { window.dispatchEvent(new Event('ogdil-ekranokuyucu')); } catch (e) { }
    }
  };

  // Akıllı saat: when the student spoke into the watch, the result goes to the watch as a
  // notification. The score is the page's own sim() (micRun: ≥ .8 is "Harika telaffuz").
  function saatSonuc(text) {
    try {
      var hedef = String(window.ogdilIpucu || '');
      var puan = hedef && typeof window.sim === 'function' ? +window.sim(text, hedef) : -1;
      A.saatSonuc(text, isFinite(puan) ? puan : -1, hedef);
    } catch (e) { }
  }
  window.ogdilSaatBagli = function () {
    try { return !!A.saatBagli(); } catch (e) { return false; }
  };

  // Is a screen reader (TalkBack) on? index.html turns on its "görme desteği" mode when it is.
  window.ogdilEkranOkuyucu = function () {
    try { return !!A.ekranOkuyucu(); } catch (e) { return false; }
  };

  // Internet check: navigator.onLine is true on a Wi-Fi with no internet, so ask Android.
  window.ogdilCevrimici = function () {
    try { return !!A.cevrimici(); } catch (e) { return navigator.onLine !== false; }
  };

  // Büyüteç: touch and hold the screen to magnify (Android 9+).
  window.ogdilBuyutecVar = function () {
    try { return !!A.buyutecVar(); } catch (e) { return false; }
  };
  window.ogdilBuyutec = function (on) {
    try { A.buyutec(!!on); } catch (e) { }
  };

  var tts = {
    onPosition: function (cb) { posCb = cb; },
    speak: function (text, o) {
      var rate = (o && +o.rate) || 1;
      return new Promise(function (res) {
        var id = 's' + (++seq);
        speaking[id] = { res: res, rate: rate };
        A.speak(id, String(text || ''), rate);
      });
    },
    stop: function () {
      A.stopSpeak();
      Object.keys(speaking).forEach(function (id) { var s = speaking[id]; delete speaking[id]; s.res(); });
      return Promise.resolve();
    }
  };

  var dictation = {
    onPartial: function (cb) { partialCb = cb; },
    onFinal: function (cb) { finalCb = cb; },
    start: function () {
      return new Promise(function (res, rej) {
        startWait = { res: res, rej: rej };
        // The page puts the sentence it expects in window.ogdilIpucu (see listen() in index.html);
        // without internet, the offline recognizer listens for that sentence's words.
        A.startListen(String(window.ogdilIpucu || ''));
      });
    },
    stop: function () { A.stopListen(); return Promise.resolve(); }
  };

  var downloads = {
    save: function (o) {
      return new Promise(function (res, rej) {
        var data = o && o.data;
        var name = String((o && o.filename) || 'ogdil-dosya');
        if (!(data instanceof Blob)) data = new Blob([String(data == null ? '' : data)], { type: 'text/plain;charset=utf-8' });
        var r = new FileReader();
        r.onload = function () {
          var url = String(r.result), b64 = url.slice(url.indexOf(',') + 1);
          if (A.save(name, data.type || '', b64)) res(); else rej({ code: 'hata' });
        };
        r.onerror = function () { rej({ code: 'hata' }); };
        r.readAsDataURL(data);
      });
    }
  };

  var caps = { tts: tts, dictation: dictation, downloads: downloads };
  window.claude = window.claude || {};
  window.claude.use = function (name) { return Promise.resolve(caps[name] || null); };
})();
