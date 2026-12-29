# Bypass Kit 0.2 Mobile — VPN-клиент для Android: Обход DPI (ByeDPI), Свой сервер, Cloudflare Workers

Мобильная версия **Bypass Kit** для телефонов на Android 8.0+ (отдельный проект; Windows-версия — в репозитории [Terir66/BypassKit](https://github.com/Terir66/BypassKit)). Весь трафик телефона идёт через системный VPN-интерфейс (`Android VpnService`), внутри которого работают **sing-box 1.14.12** (libbox) и **ByeDPI 0.17.3**. Интерфейс на русском языке, две темы оформления (светлая и тёмная).

## Скачать

Готовые APK — в разделе **Releases**: [Bypass Kit 0.2 для Android](https://github.com/Terir66/BypassKit-Mobile/releases/latest). Версия 0.2 ставится поверх 0.1 (тот же ключ подписи, versionCode 2).

| Файл | Для кого | Размер |
|---|---|---|
| `BypassKit-0.2-arm64-v8a.apk` | большинство современных телефонов (64-битный ARM) | ~38 МБ |
| `BypassKit-0.2-armeabi-v7a.apk` | старые 32-битные устройства | ~38 МБ |
| `BypassKit-0.2-x86_64.apk` | эмуляторы Android (x86_64) | ~40 МБ |
| `BypassKit-0.2-universal.apk` | универсальный (arm64-v8a + armeabi-v7a + x86_64) | ~93 МБ |

Требования: **Android 8.0+** (minSdk 26), свободное место ~150 МБ, разрешение на установку APK из неизвестных источников. При первом запуске Android 13+ спросит разрешение на уведомления (для статуса VPN в шторке), при первом подключении — подтверждение создания VPN-подключения.

### Что нового в 0.2

- **Подбор серверов теперь быстрый**: 4 независимых libbox-слота проверяют серверы параллельно (у каждого свой SOCKS-порт и свой cache-файл). Остановка — после 4 рабочих серверов с лучшим ≥ 10 Мбит/с либо после 48 проверенных. На эмуляторе подбор занимает **5–12 секунд** вместо минут; при переключении на «Свой сервер» с включённым автоподбором он запускается сам.
- **Исправлен запуск VPN**:
  - DNS прямого resolver'а (`dns-direct`) теперь идёт через `detour: direct` (прямой outbound), а не через `proxy` — раньше в режиме «Свой сервер» серверы, заданные доменом, не могли резолвиться (запрос к 1.1.1.1 уходил в тот же proxy), а `detour` на «пустой» direct отвергался sing-box.
  - В «Обходе DPI» DNS идёт напрямую на `1.1.1.1` (UDP 53) через защищённый сокет — не зависит от UDP-проксирования ByeDPI и DNS провайдера; DoH через ByeDPI не используется (TLS-сессия рвётся).
  - Для foreground-сервиса `specialUse` добавлен `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE">` (требование Android 14+); `startForeground`, `VpnRuntime.start` и `establishTun` защищены от необработанных исключений.
  - В «Журнал» пишутся этапы запуска: `VPN: ByeDPI запущен`, `VPN: запуск ядра sing-box…`, `VPN: ядро sing-box запущено`, ошибки с классом исключения.
  - Причина неудачного подключения теперь показывается красным текстом прямо на главном экране (раньше — только в «Журнале»).

## Скриншоты

<p>
  <img src="docs/main-light.png" width="250" alt="Главный экран">
  &nbsp;
  <img src="docs/main-connected.png" width="250" alt="Подключено: обход DPI">
  &nbsp;
  <img src="docs/settings-dark.png" width="250" alt="Настройки, тёмная тема">
</p>

## Режимы

| Режим | Что делает | Скорость | Когда использовать |
|---|---|---|---|
| **Обход DPI** (ByeDPI) | Настоящий VPN-интерфейс для всего телефона: TUN → локальный SOCKS5 ByeDPI → напрямую в сеть. ByeDPI обходит SNI/DPI-блокировки (YouTube, Discord и т.п.) | Без прокси-сервера, ограничена только каналом | Основной режим для YouTube/Discord. **IP не меняется** — заблокированные по IP сайты (например, Telegram/Instagram в РФ) через него не откроются |
| **Свой сервер** | TUN → выбранный сервер: VLESS (в т.ч. Reality), VMess, Trojan, Shadowsocks (в т.ч. obfs), Hysteria2/Hy2, TUIC, AnyTLS; свои ссылки и подписки, 13 публичных списков РФ, кнопка «Подобрать» | Зависит от сервера | Когда нужен другой IP / всё заблокированное: 4K, Telegram, Instagram и т.д. |
| **Cloudflare Workers** | TUN → VLESS over WebSocket/TLS на собственный Worker (WS-путь + UUID; кнопка «Скопировать код Worker» кладёт готовый `worker.generated.js` в буфер обмена) | 10–40 Мбит/с | Свой бесплатный сервер: нужен аккаунт Cloudflare и развёрнутый Worker |

> Tor Snowflake в мобильную версию 0.2 **не входит** — на телефоне доступны три режима: «Свой сервер», «Cloudflare Workers» и «Обход DPI».

## Как пользоваться

### Обход DPI (ByeDPI)

1. Выберите плитку **«Обход DPI»**. Встроено **118 способов** (эвристики ByeDPI, списки из NetFix Mobile): «От пользователей 1–6» (6), «YouTube видео 1–8» (8), «Общие 1–73» (73), «Свежие 1–31» (31); к ним добавляются способы с GitHub и ваши собственные.
2. При включённой настройке «Автоподбор при запуске» способ проверяется автоматически; проверка идёт по 13 хостам (YouTube: 6, Discord: 7) через SOCKS5 ByeDPI, как на Windows-версии: 5 с на хост, повтор неудачных (7,5 с), если прошло ≥ 8 хостов. Результат — «Работает · сайты 13 из 13 · YouTube 6/6 · Discord 7/7» или «сайты N из 13».
3. **Проверить** — проверить текущий способ; **Подобрать** — перебрать способы и выбрать лучший; **Обновить** — загрузить актуальные списки с GitHub (`rupleide/NetFixMobile`); **Добавить** — вставить строку аргументов ByeDPI (например `-d1 -s1+s -f-1 -Qr -a1`) или текст «Способ NetFix «Название» …» и сразу проверить; **Удалить** — удалить свой способ; **Все способы (N)** — список с результатами проверки; **Копировать команду** — команда `ciadpi` в буфер обмена (для Windows-версии).
4. Нажмите кнопку питания **ВКЛЮЧИТЬ**. При включённой проверке связи приложение убедится, что YouTube открывается через выбранный способ, иначе отключится и подскажет нажать «Подобрать».
5. **Проверить подключение** — внешний IP и доступность 8 сайтов (YouTube, Instagram, Telegram Web, WhatsApp, X, Discord, Medium, ChatGPT) через активный VPN.

> Режим «Обход DPI» помогает только против SNI/DPI-блокировок. Если сайт заблокирован по IP — используйте «Свой сервер» или «Cloudflare Workers». Внешний IP в этом режиме остаётся вашим.

### Свой сервер

1. Выберите плитку **«Свой сервер»**. По умолчанию загружаются **13 публичных списков** с GitHub (`splate`, `igareck`, `0xRadikal`, `snakem` — ~1400 конфигураций, обновление каждый час и по кнопке «Обновить»).
2. Переключатель **«Публичные списки» ↔ «Своя ссылка»** позволяет вставить ссылку-конфигурацию (`vless://`, `vmess://`, `trojan://`, `ss://`, `hysteria2://`/`hy2://`, `tuic://`, `anytls://`) или URL подписки (`https://…`, base64 или plain).
3. **Подобрать** — проверить серверы (доступность через `cp.cloudflare.com/generate_204` и скорость загрузки с Cloudflare). Проверка идёт в 4 потока; подбор останавливается, когда найдено 4 рабочих сервера и лучший из них ≥ 10 Мбит/с, либо после 48 проверенных; лучший сервер выбирается автоматически. Обычно занимает 5–15 секунд, прогресс виден в строке «Подбор: проверено N · рабочих K». При включённом «Автоподборе» подбор запускается сам при переходе на «Свой сервер» (если в этой сессии ещё не выполнялся).
4. Стрелками «Предыдущий/Следующий сервер» можно выбрать другой сервер (в т.ч. во время активного подключения — оно перезапустится на новом). Если сервер не отвечает при проверке связи, подключение отменяется с подсказкой.
5. Нажмите **ВКЛЮЧИТЬ** — после установки VPN приложение проверит внешний IP через `api.ipify.org`.

### Cloudflare Workers

1. Выберите плитку **«Cloudflare Workers»**. Приложение само генерирует **UUID** и **Путь WebSocket** (`/ws-…`).
2. **Скопировать код Worker** — в буфер обмена попадёт готовый JavaScript (`worker.generated.js`) с вашими UUID и путём WS. Разверните его в Cloudflare (Workers → Create Worker → вставить код → Deploy).
3. Вставьте адрес Worker (`https://имя.аккаунт.workers.dev`) в поле «Адрес Worker» и нажмите **ВКЛЮЧИТЬ**. Проверка связи идёт через `api.ipify.org`; если Worker не отвечает — подключение отменяется с подсказкой (можно отключить «Проверять связь после включения» в настройках).

### Настройки

- **Оформление**: светлая / тёмная тема (кнопка со значком луны/солнца в шапке главного экрана переключает тему в один клик; выбор сохраняется).
- **Автоподбор при запуске** — «Обход DPI»: автопроверка выбранного способа; «Свой сервер» → «Публичные списки»: автоподбор лучшего сервера при старте и при переходе на «Свой сервер».
- **Проверять связь после включения** — «Обход DPI»: YouTube открывается; «Свой сервер»/«Cloudflare Workers»: внешний IP получен; иначе подключение отменяется.
- **DNS через VPN (DoH)** — Cloudflare 1.1.1.1, Google 8.8.8.8, Quad9, AdGuard (для режимов «Свой сервер» и «Cloudflare Workers»; в «Обходе DPI» DNS идёт напрямую на 1.1.1.1 UDP/53).
- **MTU VPN-интерфейса** — 1500 / 1400 / 1280.
- **Стек TUN** — `gvisor` (по умолчанию, рекомендуется, работает на Android) или `mixed`.
- **Strict route** — запрет трафика мимо VPN при недоступном туннеле.
- **Напрямую мимо VPN** — домены и IP/CIDR через запятую/новую строку (банки, госуслуги, локальные сервисы) идут напрямую; приватные диапазоны и так исключены.
- **Подробный журнал** — уровень `info` для sing-box: в «Журнал» попадают DNS/маршрутизация/подключения ядра (ошибки ядра показываются всегда).

**Журнал** (иконка в шапке): все действия, проверки, сообщения ядра sing-box, ошибки подключения; кнопка «Очистить». Журнал и настройки сохраняются между запусками (SharedPreferences).

## Отличия от Windows-версии 0.1

- Нет режима **Tor Snowflake** (на Android не портирован).
- VPN-ядро — **libbox (sing-box) для Android** через `VpnService`; ByeDPI (`libciadpi.so`) запускается отдельным процессом из нативного каталога приложения, его исходящие сокеты защищаются от петли через `protect.sock` (JNI → `VpnService.protect`) — аналог `bin\byedpi` + protect-пути на Windows.
- Список способов, проверка 13 хостов, публичные списки серверов, парсер ссылок, генератор Worker-кода и логика UI повторяют десктопную версию 0.1; оформление адаптировано под телефон (Compose Material 3).
- В режиме «Обход DPI» DNS идёт напрямую на `1.1.1.1` (UDP 53) через прямой защищённый сокет (на Windows DNS уходит в туннель, в мобильной версии — нет, чтобы не зависеть от UDP в ByeDPI).
- Подбор серверов на телефоне идёт в 4 потока; порог ранней остановки: 4 рабочих сервера и ≥ 10 Мбит/с (на Windows по умолчанию 5 и 15 Мбит/с, настраивается в конфиге), лимит — 48 серверов.

## Сборка из исходников

Что нужно:

- JDK 17+ (проверено на Android Studio JBR, Java 25); путь к нему можно прописать в `gradle.properties` (`org.gradle.java.home=...`).
- Android SDK: `platforms;android-37.0`, `build-tools;36.0.0` (или новее), `platform-tools`; переменная `ANDROID_HOME` или `local.properties` (`sdk.dir=...`).
- Для пересборки нативных библиотек — Android NDK r28c (не обязательно: готовые `libciadpi.so` и `libbkprotect.so` уже лежат в `app/src/main/jniLibs/`).
- **`app/libs/libbox.aar`** (114 МБ) в репозиторий не входит (ограничение GitHub на размер файла). Скачайте его перед сборкой:

```powershell
mkdir app\libs -Force
curl.exe -L -o app\libs\libbox.aar https://github.com/singbox-libbox/libbox-android/releases/download/1.14.12/libbox.aar
# SHA-256: 32afbb74594012878ae6b7cdb54cc964fb5f302de9ab73a1e1ca1c2659d3fa46
```

Сборка:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug     # отладочный APK (splits по ABI: app\build\outputs\apk\debug\app-x86_64-debug.apk и др.)
.\gradlew.bat :app:assembleRelease    # подписанный release (apk\release\app-arm64-v8a-release.apk, app-armeabi-v7a-release.apk, app-x86_64-release.apk, app-universal-release.apk)
```

Стек: Kotlin 2.2.10, Jetpack Compose (BOM 2026.02.01, Material 3), AGP 9.5.0, Gradle 9.6.0, `compileSdk`/`targetSdk` 37, `minSdk` 26. Код приложения — в `app/src/main/java/com/terir66/bypasskit/`.

**Подпись release.** Ключ и `keystore.properties` в репозиторий не входят (см. `.gitignore`). Формат `keystore.properties` в корне проекта:

```properties
storeFile=work/keystore/bypasskit-release.jks
storePassword=…
keyAlias=bypasskit
keyPassword=…
```

Если файла нет, `assembleRelease` соберёт неподписанный APK. Для публикации обновлений используйте тот же ключ, которым подписаны релизы 0.1 и 0.2 (тогда новый APK ставится поверх старого без удаления).

**Нативные библиотеки.** `native/build.ps1` пересобирает `libbkprotect.so` (из `native/bkprotect.c`) и `libciadpi.so` (ByeDPI 0.17.3, исходники `hufrea/byedpi` в `work\byedpi_src\byedpi-main`) тремя компиляторами NDK r28c (`*-linux-android26-clang`). `libciadpi.so` — это обычный PIE-исполняемый файл ByeDPI, переименованный в `.so`, чтобы Android упаковал его в `nativeLibraryDir` и разрешил запуск из приложения (на Android 10+ запуск бинарников из `filesDir` запрещён).

## Структура проекта

```
app/src/main/java/com/terir66/bypasskit/
  AppController.kt      состояние UiState, вся логика: DPI-проверки, списки серверов, подключение/проверка, журнал
  ConfigBuilder.kt      конфиги sing-box: TUN + outbound для DPI / ссылки / Worker, probe-конфиг
  DpiMethods.kt         способы ByeDPI: встроенные, GitHub-обновление, свои, проверка аргументов
  DpiMethodsData.kt     сгенерированный список 118 встроенных способов (NetFix Mobile)
  DpiProber.kt          проверка способов через SOCKS5 ByeDPI (13 хостов YouTube/Discord)
  LibboxProber.kt       проверка сервера через libbox (локальный SOCKS5 без TUN) + замер скорости
  LinkParser.kt         парсер vless/vmess/trojan/ss/hysteria2/tuic/anytls и подписок
  Net.kt                HTTP, SOCKS5-клиент, TLS/HTTP-запросы через SOCKS5
  vpn/BoxVpnService.kt  VpnService: TUN, libbox CommandServer, запуск ByeDPI, protect.sock, события
  vpn/PlatformImpl.kt   PlatformInterface для libbox (интерфейсы, монитор сети, openTun)
  vpn/ProtectServer.java JNI-обёртка protect.sock
  ui/                   Compose-экраны: главный, настройки, журнал, тема, компоненты
app/src/main/jniLibs/<abi>/   libciadpi.so, libbkprotect.so
app/src/main/assets/worker.template.js  шаблон Cloudflare Worker
native/                 bkprotect.c, build.ps1
docs/                   скриншоты для README
licenses/               тексты лицензий сторонних компонентов
```

## Лицензии и благодарности

- **Bypass Kit Mobile** — GPL-3.0-or-later, см. [LICENSE](LICENSE).
- **sing-box / libbox** 1.14.12 (`singbox-libbox/libbox-android`) — Copyright (C) 2022 nekohasekai, GPL-3.0-or-later с дополнительным условием о названии; полный текст — [licenses/sing-box-LICENSE.txt](licenses/sing-box-LICENSE.txt).
- **ByeDPI** 0.17.3 (`hufrea/byedpi`) — MIT, [licenses/byedpi-LICENSE.txt](licenses/byedpi-LICENSE.txt).
- Списки способов обхода DPI взяты из **NetFix Mobile** (`rupleide/NetFixMobile`, GPL-3.0), обновляются с GitHub приложением.
- Публичные списки серверов: `splatedk-web/vless-splate-configs-country`, `igareck/vpn-configs-for-russia`, `0xRadikal/Free-v2ray-Configs`, `snakem982/proxypool`.

## Заметки и ограничения

- Бесплатные серверы из публичных списков часто недоступны: используйте «Подобрать» или «Обновить» позже; свой сервер/подписка надёжнее.
- Проверка сервера и speed-тест идут через `cp.cloudflare.com` и `speed.cloudflare.com`; при их блокировке сервер может считаться нерабочим.
- В режиме «Обход DPI» внешний IP не меняется, а сайты, заблокированные по IP (Telegram, Instagram, X и др. в РФ), останутся недоступны — это ограничение самого метода, а не приложения (на Windows-версии так же).
- Проверено на эмуляторе Android 16/17 (x86_64, API 37), версия 0.2: обход DPI 13/13, подключение и проверка YouTube через TUN, «Свой сервер» с автоподбором (5–12 с, 11–12 проверенных серверов, лучший — Shadowsocks Великобритания) и проверкой 8/8 сайтов, режим Cloudflare Workers (запуск, валидация, обработка недоступного Worker), настройки, темы, журнал, добавление/удаление способов. На реальном телефоне сборка не проверялась.
- Если на телефоне VPN не запускается — причина теперь видна красным текстом на главном экране и в «Журнале» (строки `VPN: …`, `sing-box: …`, `ByeDPI …`). Пришлите последние строки журнала в Issues — это позволит точно определить причину.
