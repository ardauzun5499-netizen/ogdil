# Ögdil'i Claude olmadan geliştirmek

Ögdil artık Claude'a bağlı değil. Uygulamanın tamamı bu klasörde; açmak, değiştirmek ve dağıtmak için üyelik gerekmez.

## Abonelik bitmeden yapılacaklar

1. **Bu klasörü yedekle.** USB'ye ve GitHub'a birer kopya koy.
2. **Telefon imza anahtarını koru:** aslı `%USERPROFILE%\OgdilAndroid\signing`, kopyası bu klasörde `android\signing`. Bu klasörü USB'ye kopyalarsan anahtar da yedeklenir. **Ogdil-Proje'yi birine verirken ya da ziplerken önce `android\signing` klasörünü çıkar;** içinde anahtarın şifresi de var. Anahtar kaybolursa telefondaki Ögdil'i güncelleyemezsin; silip yeniden kurman gerekir, öğrenci kayıtları da gider. GitHub'a **asla** koyma.
3. **APK derlemek için gereken parçalar** da bu klasörde (`android\vendor`). Klasörün tamamını kopyalaman yeter. Java 17 ve Android SDK ise bilgisayara ayrıca kurulur.
4. **Claude'daki Ögdil'de öğrenci kaydı varsa yedeğini al.** Son yedek 16 Aralık tarihli (`Masaüstü\ogdil-yedek-claude.json`). Yeni sürümde giriş sayfasındaki **💾 Yedekten geri yükle** ile açılır.
5. **Büyük ve zor değişiklikleri bu ay iste.** Küçük metin düzeltmelerini sonra kendin yaparsın.

## Bir şeyi değiştirmek

Gereken tek program bir metin düzenleyici: [Visual Studio Code](https://code.visualstudio.com) ücretsizdir.

1. `uygulama\index.html` dosyasını aç.
2. `Ctrl+F` ile ekranda gördüğün yazıyı ara.
3. Yazıyı değiştir, `Ctrl+S` ile kaydet.
4. `CALISTIR.cmd` ile aç, değişikliğe bak. Açıksa sayfayı `F5` ile yenile.
5. Kontrolü çalıştır:

```powershell
powershell -ExecutionPolicy Bypass -File araclar\kontrol.ps1
```

`SORUN` yazarsa `Ctrl+Z` ile geri al ya da kayıtlı son sağlam sürüme dön (aşağıda, "Sürümleri bu bilgisayarda saklamak").

**En sık yapılan hata:** Metinler tek tırnak içindedir. İçine kesme işareti yazacaksan düz `'` değil, kıvrık `’` kullan: `Ankara’ya`. Düz tırnak bütün uygulamayı durdurur.

### Yeni kelime eklemek

`v:[` ile başlayan listelerde her kelime şu düzendedir: kelime, resim, anlam, örnek cümle, İngilizcesi.

```js
['kutlamak','🥳','Özel bir günü sevinçle anmak.','Bayramı ailemle kutluyorum.','to celebrate'],
```

Bir satırı kopyala, altına yapıştır, içini değiştir. Sondaki virgülü unutma.

**Sırayı bozma:** Günlük görevlerde (`GUNG`) yeni satırı hep en sona ekle. Öğrencinin ilerlemesi sıra numarasıyla tutulur; araya eklersen kayıtlar kayar.

## Kod haritası

Bölüm başlıklarını `Ctrl+F` ile ara; satır numaraları değişir, başlıklar değişmez.

| Değiştireceğin şey | Aranacak yazı |
|---|---|
| Durakların kelimeleri, kalıpları, hikâyeleri | `İÇERİK ----------` |
| İleri duraklar (B1–C2) | `İLERİ YOLCULUK` |
| 1. durak (A0, Gürcistan) ve resimli sorular | `1. DURAK (A0` |
| 6. sınıfa göre dil bilgisi | `6. SINIF UYARLAMASI` |
| Sınavdaki soru sayısı ve zorluk | `ZORLUK BASAMAKLARI` |
| Kazanım eşleştirmeleri | `ÖĞRENME ÇIKTILARI`, `MAARİF ESASLI` |
| Yazma görevleri | `DURAK YAZMA GÖREVLERİ` |
| Matematik, Fen, Sosyal kelimeleri | `DERS DİLİ:` |
| Günlük görev, bilmece, konuşma kartı | `YARATICI KÖŞELER` |
| Tartışma konuları | `TARTIŞMA KÖŞESİ` |
| Gizli erişim kaydı (kim ne zaman girdi) | `GİZLİ ERİŞİM KAYDI` |
| Ön bilgi testi | `ÖN BİLGİ TESTİ` |
| Tekrar kutusu | `TEKRAR KUTUSU` |
| Filmler | `ÖGDİL SİNEMASI` |
| Öğretmen dönütü | `DÖNÜT DESTEĞİ` |
| Öğretmen paneli | `ÖĞRETMEN PANELİ` |
| Sertifika | `SERTİFIKA ----------` |
| Papağan asistan | `ÖGDİL ASİSTANI` |
| Büyüteç ve görme desteği | `GÖRME DESTEĞİ ----------` |
| Bilgisayar–telefon eşitleme | `LENOVO–TELEFON` |
| Proje hakkında sayfası | `function vProje` |
| Renkler | dosyanın başındaki `:root` |

## Telefon uygulamasını (APK) yenilemek

Bu bilgisayarda Java 17 ve Android SDK kurulu. İmza anahtarı `android\signing` içinde hazır (GitHub'a gitmez, `.gitignore` içindedir). Gereken hazır parçalar da `android\vendor` içinde (yaklaşık 280 MB, GitHub'a gitmez).

Sürüm numarasını bir artırarak derle. En son hazırlanan 1.56 (61); sıradaki 62'dir:

```powershell
powershell -ExecutionPolicy Bypass -File android\build.ps1 -VersionCode 62 -VersionName 1.57
```

Çıkan `android\Ogdil.apk` dosyasını telefona gönder, üzerine kur. **Eskisini kaldırma**; kaldırırsan kayıtlar silinir.

> Hazır dosya bu klasörün en üstündeki `Ogdil-1.56.apk`. Yeni derlediğin dosyayı da `Ogdil-1.57.apk` gibi adlandırıp buraya koy.

### Başka telefonlara karekodla kurmak

`TELEFONA-KUR.cmd` dosyasına çift tıkla, Windows'un izin sorusuna **Evet** de. Telefon aynı Wi-Fi'de normal kamerasıyla karekodu okutur ve en yeni `Ogdil-*.apk` dosyasını bu bilgisayardan indirir. İnternet gerekmez.

Yalnızca indirme sayfası, logo ve APK paylaşılır; öğrenci kayıtlarına ulaşılamaz. Güvenlik duvarı izni pencere kapanınca silinir. Herkese açık ağlarda kullanma.

## Lenovo'yu yenilemek

Kurulum dosyaları `lenovo` klasöründe: `windows` (açılışta Ögdil gelir) ve `linux` (Linux Mint ve Ögdil OS görünümü).

1. `lenovo\PAKET-HAZIRLA.cmd` dosyasına çift tıkla. Kurulum dosyalarını en son uygulamayla birleştirir, `lenovo\hazir` klasörünü açar.
2. Windows için `Ogdil-B50`, Linux için `Ogdil-B50-Linux` klasörünü USB'ye kopyala. `Ogdil-Telefona-Kur` klasörü başka telefonlara karekodla kurulum içindir (Windows).
3. Lenovo'da Ögdil'i kapat. Windows'ta `KUR.cmd`'ye çift tıkla; Linux'ta paketin klasöründe `sudo bash kur.sh` yaz. Öğrenci kayıtları silinmez.

`KUR.cmd`'yi **yalnızca Lenovo'da** çalıştır. Ayrıntılar paketin içindeki `OKU-BENI.txt` dosyasında. Linux betiklerini düzenlersen satır sonlarını LF bırak; hazırlama dosyası bozuksa uyarır.

## Sürümleri bu bilgisayarda saklamak

Git kurulu, ilk sürüm 17 Aralık 2026'da kaydedildi. İnternet ve hesap gerekmez. Komutları bu klasörde yaz: klasörü aç, adres çubuğuna `powershell` yazıp Enter'a bas.

Değişikliği kaydetmek (tırnak içine ne yaptığını yaz):

```powershell
git add -A
git commit -m "3. durağa yeni kelimeler"
```

Kayıtları görmek. Her satırın başındaki kod o sürümün adıdır:

```powershell
git log --oneline
```

Kaydetmediğin değişikliği silip son kayda dönmek:

```powershell
git restore uygulama/index.html
```

Daha eski bir sürüme dönmek (`KOD` yerine listedeki kodu yaz):

```powershell
git restore --source=KOD uygulama/index.html
```

`git restore` kaydedilmemiş değişikliği geri gelmeyecek biçimde siler; önce emin ol. Sürümler bu klasördeki gizli `.git` klasöründe durur. Bilgisayar bozulursa onlar da gider, bu yüzden klasörü USB'ye de kopyala.

## Sürümleri GitHub'da saklamak

Ögdil'in bütün sürümleri gizli depoda: [github.com/ardauzun5499-netizen/ogdil](https://github.com/ardauzun5499-netizen/ogdil). Yalnızca hesabınla girince görünür; girmeden bakan 404 görür.

Yukarıdaki `git add` ve `git commit` adımlarından sonra GitHub'a göndermek:

```powershell
git push
```

GitHub yeniden izin isterse açılan sayfada giriş yap ve **Authorize** de.

**Başka bilgisayara indirmek:** Depoda yeşil **Code** → **Download ZIP**. ZIP'i ayıkla, `CALISTIR.cmd` dosyasına çift tıkla.

GitHub'da **olmayanlar:** telefon dosyası (APK), imza anahtarı, `android\vendor` ve öğrenci kayıtları. Bunların yedeği için klasörü USB'ye de kopyala. TÜBİTAK başvurusu bitene kadar depoyu gizli tut.

## Yapay zekâdan ücretsiz yardım almak

- Claude'un ve benzeri araçların ücretsiz sohbetleri küçük işler için yeter; günlük sınırları vardır.
- Dosyanın tamamını yapıştırma, sığmaz. Yalnızca ilgili bölümü ver ve şunu yaz: *"Bu, tek dosyalık bir HTML uygulamasının bir bölümü. Yalnızca şu satırı değiştir, gerisine dokunma."*
- Öğrenci adı ya da yedek dosyası yapıştırma.
- Uygulamanın içindeki asistan için ücretsiz ve internetsiz yol [sinif-sunucusu/KURULUM.html](sinif-sunucusu/KURULUM.html) dosyasında (Ollama) anlatılıyor.

## Bozulmaması gerekenler

- Öğrenci kayıtları `%USERPROFILE%\Ogdil-Kayitlar` klasöründedir. Silme.
- `araclar\calistir.ps1` içindeki `48770` sayısını değiştirme; eski kayıtlar görünmez olur.
- Telefon, Lenovo ve `Ogdil-Internetsiz` kopyaları bu klasörden ayrıdır. Buradaki değişiklik onlara kendiliğinden gitmez.
