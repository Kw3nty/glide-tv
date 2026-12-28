# Сторонние компоненты

| Компонент | Лицензия | Где используется |
|---|---|---|
| [Wikimedia Commons](https://commons.wikimedia.org/) | CC BY, CC BY-SA, CC0, общественное достояние | [Базовая подборка с авторами и лицензиями](app/src/main/assets/scenes/index.json) и миниатюры WebP включены в APK. Для результатов поиска авторы, ссылки и лицензии загружаются из Commons через `videoinfo` и доступны при удержании OK на карточке. Страница работы: `https://commons.wikimedia.org/?curid=` + `id`. Приложение уменьшает и кадрирует миниатюры, вписывает медиа в экран, добавляет снег к двум фото базовой подборки. Миниатюры и адаптации CC BY-SA, в том числе на скриншотах, распространяются под лицензией оригинала. |
| [Wallhaven API](https://wallhaven.cc/help/api) | [Условия Wallhaven](https://wallhaven.cc/terms), права принадлежат авторам | Статичные обои и слайд-шоу. Онлайн-поиск SFW, категория General. Удерживайте OK для ссылки на страницу работы. Файлы Wallhaven в APK не включены. |
| [Pixabay Videos API](https://pixabay.com/api/docs/#api_search_videos) | [Pixabay Content License](https://pixabay.com/service/license-summary/) | Видео и миниатюры загружаются по сети при выборе этого источника. Автора и ссылку можно посмотреть, удерживая OK. Используется личный ключ; ответы поиска кешируются на 24 часа. |
| [Stanford Javascript Crypto Library 1.0.8](https://github.com/bitwiseshiftleft/sjcl/tree/1.0.8) | [BSD-2-Clause](app/src/main/assets/pixabay/SJCL-LICENSE.txt) | AES-GCM в форме для телефона. [sjcl.js](app/src/main/assets/pixabay/sjcl.js) поставляется локально. |
| [Unsplash](https://unsplash.com/license) | Unsplash License | [Горный пейзаж](https://images.unsplash.com/photo-1506905925346-21bda4d32df4) — кадрирование и обработка для `peaks.webp`. Ранее загруженный фон может оставаться в кеше до смены. |
| [Open-Meteo](https://open-meteo.com/en/terms) и [GeoNames](https://www.geonames.org/) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) для данных прогноза, [CC BY](https://www.geonames.org/about.html) для городов | Температура округлена, коды WMO переведены в текст. Бесплатный API Open-Meteo для некоммерческого использования; для коммерческого распространения проверьте тариф и условия API. |
| [CleanYourTV](https://github.com/Gathin23/cleanyourtv) — списки `examples/*/debloat.txt` | MIT, © 2026 Gathin | `app/src/main/assets/debloat_db.json` (сгенерирован `tools/gen_debloat_db.py`), полный текст лицензии: `app/src/main/assets/licenses/CleanYourTV-LICENSE.txt` |
| [libadb-android](https://github.com/MuntashirAkon/libadb-android) | GPL-3.0-or-later **или** Apache-2.0 (используем Apache-2.0) | встроенный ADB-клиент |
| [spake2-java](https://github.com/MuntashirAkon/spake2-java) | Apache-2.0 | зависимость libadb (сопряжение) |
| [Bouncy Castle](https://www.bouncycastle.org/) | MIT | сертификат ADB-ключа |
| [ZXing core](https://github.com/zxing/zxing) | Apache-2.0 | QR-код страницы сопряжения |
| [HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) | Apache-2.0 | доступ к системному Conscrypt для TLS-сопряжения |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | Apache-2.0 | асинхронность |

## Wikimedia Commons — скриншоты поиска / search screenshots

Images are resized and cropped to fit the cards; videos are shown as still frames. Original media and CC BY-SA adaptations retain their respective licenses. For the built-in fireplace, campfire, holiday scene, Tarantula Nebula and Orion clips, see the [starter catalog](app/src/main/assets/scenes/index.json).

| Artwork / original file | Creator | License |
|---|---|---|
| [Campfire Flames](https://commons.wikimedia.org/?curid=117613580) · [Campfire, Sardinia](https://commons.wikimedia.org/?curid=205115558) | Free Nature Stock · Thyrome | [CC0](https://creativecommons.org/publicdomain/zero/1.0/) |
| [A campfire in the mountains](https://commons.wikimedia.org/?curid=147034921) | Dudley | Public domain |
| [Campfire and sparks in Anttoora 3](https://commons.wikimedia.org/?curid=10230688) · [Kaberneeme campfire site](https://commons.wikimedia.org/?curid=30543047) | kallerna · Abrget47j | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) |
| Tri tably sedlo saddle, official campfire site [01](https://commons.wikimedia.org/?curid=191785797) / [02](https://commons.wikimedia.org/?curid=191785799) | ZemplinTemplar | [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/) |
| [Veil Nebula – NGC6960](https://commons.wikimedia.org/?curid=30574320) | Ken Crawford | [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/) |
| [Euclid’s first images – the Horsehead Nebula](https://commons.wikimedia.org/?curid=158943603) | ESA/Euclid/Euclid Consortium/NASA; image processing by J.-C. Cuillandre (CEA Paris-Saclay), G. Anselmi | [CC BY-SA 3.0 IGO](https://creativecommons.org/licenses/by-sa/3.0/igo/) |
| [Milky Way](https://commons.wikimedia.org/?curid=7841465) · [Carina Nebula](https://commons.wikimedia.org/?curid=21748655) · [VST images the Lagoon Nebula](https://commons.wikimedia.org/?curid=30759954) | ESO | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [California nebula from Estonia](https://commons.wikimedia.org/?curid=177830473) | Taavi Niittee/Tõrva Astronoomiaklubi/Tõrva Astronomy Club | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [NGC 1514 – The Crystal Ball Nebula](https://commons.wikimedia.org/?curid=192578722) | International Gemini Observatory/NOIRLab/NSF/AURA. Image processing: J. Miller & M. Rodriguez (International Gemini Observatory/NSF NOIRLab), T.A. Rector (University of Alaska Anchorage/NSF NOIRLab), D. de Martin & M. Zamani (NSF NOIRLab) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [Zoom into Webb’s view of the Serpens Nebula](https://commons.wikimedia.org/?curid=158945139) | NASA, ESA, CSA, A. Pagan (STScI) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [NGC 3372a](https://commons.wikimedia.org/?curid=53648593) | NASA, ESA, N. Smith (University of California, Berkeley), The Hubble Heritage Team (STScI/AURA); CTIO image: N. Smith (University of California, Berkeley) and NOAO/AURA/NSF | Public domain |
| Carina Nebula Webb vs Hubble [720p](https://commons.wikimedia.org/?curid=151565308) / [2160p](https://commons.wikimedia.org/?curid=151642368) | NASA’s Scientific Visualization Studio – Global Science and Technology, Inc./Mark Malanoski | Public domain |
