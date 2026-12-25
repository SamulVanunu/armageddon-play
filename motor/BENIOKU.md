# motor
CloudStream eklentilerinin çalışması için gereken sınıflar. Hepsi açık kaynaktır.

| Parça | Sürüm | Lisans | Kaynak |
|---|---|---|---|
| CloudStream library | 4.7.0 | GPL-3.0 | github.com/recloudstream/cloudstream |
| NiceHttp | 0.4.17 | GPL-3.0 | github.com/Blatzar/NiceHttp |
| Uyumluluk sınıfları (DataStore, CloudStreamApp…) | | GPL-3.0 | github.com/NuvioMedia/NuvioTV |
| jackson core, databind, annotations, module-kotlin | 2.13.1 | Apache-2.0 | github.com/FasterXML |
| jsoup | 1.21.2 | MIT | github.com/jhy/jsoup |
| Rhino | 1.8.1 | MPL-2.0 | github.com/mozilla/rhino |
| fuzzywuzzy | 1.4.0 | GPL-2.0 | github.com/xdrop/fuzzywuzzy |
| Retrofit, converter-gson | 2.9.0 | Apache-2.0 | github.com/square/retrofit |
| tmdb-java | 2.13.0 | Apache-2.0 | github.com/UweTrottmann/tmdb-java |

`libs/` içindeki jar dosyaları bu sürümlerin GitHub kaynağından derlendi.

Değişiklikler: YouTube çözücüsü çıkarıldı (NewPipeExtractor yok); `CloudflareKiller` isteği olduğu gibi geçirir, sitelerin insan doğrulamasını aşmaz; okhttp 4.12 ile derlenecek küçük düzeltmeler yapıldı.
