# Ögdil

**Yabancı uyruklu 6. sınıf öğrencileri için oyunlaştırılmış Türkçe öğrenme uygulaması.**
*Öğrenirken kaynaş!*

![Ögdil tanıtım sayfası](belgeler/gorseller/tanitim.png)

Ögdil, Türkiye'ye yeni gelen 11–12 yaşındaki öğrencilerin günlük Türkçeyi ve derslerde geçen kelimeleri öğrenmesini destekler. Öğrenci haritada duraktan durağa ilerler; öğretmen ilerlemeyi kendi panelinden izler ve dönüt verir.

- **İnternetsiz çalışır.** Yazı tipleri, Türkçe ses ve konuşma tanıma paketin içindedir.
- **Hesap istemez.** Öğrenci kayıtları cihazda durur.
- **Bilgisayarda ve Android telefonda** aynı sayfa çalışır.

## Çalıştırma

**Windows:** `CALISTIR.cmd` dosyasına çift tıklayın. Chrome ya da Edge yeterlidir; kurulum gerekmez.

**Başka telefonlara kurma:** `TELEFONA-KUR.cmd` karekod gösterir; Android telefon aynı Wi-Fi üzerinden uygulamayı internetsiz indirir. Bunun için `Ogdil-*.apk` dosyası bu klasörde olmalıdır (depoda yoktur).

**Başka bir bilgisayar:** `uygulama` klasörünü herhangi bir yerel sunucuyla açın:

```
cd uygulama
python3 -m http.server 48770
```

Sonra tarayıcıda `http://localhost:48770` adresine gidin.

## İçindekiler

| Bölüm | Ne var? |
|---|---|
| 12 durak | 8 temel durak (A0–A2+) ve isteğe bağlı 4 ileri durak (B1–C2) |
| Dört beceri | Dinleme, okuma, konuşma ve yazma; her durağın sonunda sınav |
| Dil bilgisi | Kural verilmez; öğrenci kuralı örnek metinden kendisi bulur |
| Tekrar kutusu | Yanlış yapılan soru 1 gün, 3 gün ve 1 hafta sonra yeniden gelir |
| Ders dili | Matematik, Fen Bilimleri, Sosyal Bilgiler ve Türkçe derslerinin kelimeleri |
| Öğretmen paneli | Beceri puanları, sınıfın en çok yanlış yaptığı konular, üç adımlı dönüt |
| Görme desteği | Büyük yazı, yüksek karşıtlık, sesli okuma, sesle cevap, dokununca büyüyen yazı |

İçerik; Yabancılara Türkçe Öğretim Programı (YTÖP, 2025), Türkiye Yüzyılı Maarif Modeli 6. sınıf Türkçe programı ve Avrupa Dilleri Ortak Çerçeve Programı gözetilerek hazırlandı.

## Klasörler

| Klasör | Görevi |
|---|---|
| `uygulama/` | Uygulamanın kendisi: `index.html`, yazı tipleri, ses ve konuşma tanıma dosyaları |
| `android/` | Telefon uygulamasının kaynak kodu ve derleme betiği |
| `lenovo/` | Bir bilgisayarı Ögdil bilgisayarı yapan kurulum dosyaları (Windows ve Linux Mint) |
| `sinif-sunucusu/` | İsteğe bağlı: öğretmen panelini öğretmenin kendi Google E-Tablosuna bağlayan kod |
| `araclar/` | Çalıştırma ve yayın öncesi kontrol betikleri |
| `belgeler/` | Proje metni ve TÜBİTAK hazırlığı |

Kodu değiştirmek için: [GELISTIRME.md](GELISTIRME.md) · Sürümler: [DEGISIKLIKLER.md](DEGISIKLIKLER.md)

## Durum

Uygulama çalışır durumdadır. Öğrencilerle uygulama ve etkililik araştırması henüz yapılmadı; bu yüzden öğrenmeye etkisi hakkında bir sonuç bildirilmiyor.

Uygulamanın kodu, üretken yapay zekâ yardımıyla geliştirildi. Bilgisayardaki konuşma tanıma gerçek mikrofonla henüz ayrıntılı denenmedi.

## Öğrenci bilgileri

Kullanıcılar 18 yaşından küçüktür. Okulda kullanmadan önce okul yönetiminden izin, velilerden yazılı onay alın. Öğrenci yedeklerini bu depoya koymayın.

## Lisans

Projenin kendi kodu ve içeriği için henüz bir lisans seçilmedi; bütün hakları saklıdır. Kullanılan hazır parçaların lisansları [LISANSLAR.md](LISANSLAR.md) dosyasındadır. Türkçe sesin lisansı **ticari kullanıma izin vermez**.
