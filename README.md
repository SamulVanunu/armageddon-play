# Armageddon Play

Telefon ve Android TV için video ve müzik oynatıcı. Kotlin, Jetpack Compose, VLC motoru (libVLC 3.7). En düşük sürüm Android 7.0 (API 24), hedef Android 16 (API 36).

## Derleme

    ./gradlew :app:testDebugUnitTest                       # testler
    ./gradlew :app:assembleRelease -Pkucuk                 # elden kurulacak, sıkıştırılmış APK (ARM)
    ./gradlew :app:bundleRelease                           # Google Play paketi
    ./gradlew :app:assembleRelease -Pislemci=x86,x86_64    # sanal cihaz için

Yayın sürümü için proje köküne `keystore.properties` ve `.jks` dosyasını koy. İkisini de kimseyle paylaşma; `.gitignore` dışarıda tutar.

## Kod düzeni
- `data/`: kitaplık, M3U ve yayın akışı, eklenti arayüzü, SMB, yerel dosya sunucusu, telefon-TV bağlantısı
- `plug/`: Nuvio betikleri (QuickJS), CloudStream eklentileri, depolar
- `play/`: VLC motoru, müzik servisi, uyku zamanlayıcısı, TV'ye gönderme
- `data/WebPanel.kt` ve `assets/panel.html`: tarayıcıdan ekleme sayfası; `data/Backup.kt`: telefon-TV eşitlemesi ve yedek; `data/Update.kt`: güncelleme
- `ui/`: ekranlar; TV görünümü aynı ekranları kumandaya göre düzenler

`motor/` modülü, CloudStream eklentilerinin beklediği sınıflardır; kaynakları `motor/BENIOKU.md` dosyasında yazar.

## Kurallar
- Uygulama hazır kanal, liste ya da eklenti içermez ve önermez.
- Canlı TV, liste eklenene kadar; Film ve Dizi bölümü, eklenti ya da depo eklenene kadar hiçbir yerde görünmez. Film ve Dizi içindeki Canlı TV sekmesi yalnız kanal veren eklenti varken çıkar (`ui/ChannelUi.kt`).
- Kişi profilleri `data/People.kt` içindedir. İlk kişinin kimliği boştur ve kayıt dosyaları 1.3.0'daki adlarıyla kalır; ötekilerin dosya adına kimlikleri eklenir. `App.me` kullanan kişinin kayıtlarını verir. Eklentiler ortaktır, isteyen profil kendi listesini kullanır.
- Kitaplığım bölümü eklentilerden hiçbir şey göstermez, geçmişler ayrı tutulur (`Watch.film`). Kaynak sıralaması ve rozetler `data/Film.kt` içindedir.
- Torrent yayınları açılmaz. Yetişkin içerikli eklentiler listelenmez.
- CloudStream eklentisi uygulamanın izinleriyle çalışan yabancı koddur; yalnız kullanıcının kurduğu yüklenir ve bu, eklerken söylenir.
- Bu sürüm Google Play için değildir: Play, mağaza dışından program kodu indirilmesine izin vermez.
- Sorun ararken: `adb shell setprop log.tag.ArmageddonPlay DEBUG`

## Yeni sürüm yayınlama
1. `app/build.gradle.kts` içinde `versionCode` ve `versionName` artırılır; `app/src/main/res/raw/yenilikler.json` dosyasının başına yeni sürüm iki dilde eklenir.
2. APK aynı anahtarla imzalanır: `./gradlew :app:assembleRelease -Pkucuk`
3. GitHub'da `v1.3.1` gibi bir etiketle sürüm açılır, APK eklenir. Açıklama iki dilde yazılır; uygulamadaki "Yeni sürüm" ekranı bunu gösterir:

       <!-- tr -->
       ### Eklenenler
       - …
       ### Değişenler
       - …
       ### Düzeltilenler
       - …
       <!-- en -->
       ### Added
       - …

Uygulama `releases/latest` adresine bakar, dosyanın özetini ve imzasını denetlemeden kurmaz.

## Lisans
Uygulama GPL-3.0 ile dağıtılır (`LICENSE`), çünkü CloudStream, NiceHttp ve NuvioTV kodu içerir. APK'yı birine veren, istenirse bu kaynak kodu da vermelidir. libVLC ve jcifs-ng LGPL 2.1 ile, değiştirilmeden kullanılır. Uygulamadaki Lisanslar sayfası kaldırılmamalıdır.
