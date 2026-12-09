# Calendar

## Твоя напоминалка

В ветке `android/reminders` находится отдельное приложение для Android 8.0 и новее. Цветные события можно ставить на конкретное время или на интервал в течение дня, повторять каждые N дней или по выбранным дням недели. Галочка отмечает одно выполнение. Её можно поставить в календаре или прямо в уведомлении.

Приложение хранит события на телефоне. После сохранения первого события разрешите уведомления. По умолчанию они приходят за 15 минут и в момент начала. Нажатие на уведомление открывает нужный день.

В версии 1.1 можно ограничить серию датой окончания включительно. Прошлые события и отметки остаются в календаре. В палитре есть свои цвета с необязательным названием, ползунками RGB и вводом HEX. Пометки «До еды», «Во время еды», «После еды» и текст заметки видны в карточке и в уведомлениях.

События с одинаковым исходным названием получают номера по дате и времени первого выполнения. При полном совпадении первым идёт созданное раньше событие. Перенос, переименование и удаление пересчитывают номера. Для редактирования доступно исходное название.

Для локальной сборки выполните `./gradlew -p reminder assembleDebug`. Готовый файл находится в `reminder/build/outputs/apk/debug/TvoyaNapominalka-debug.apk`. В GitHub Actions его публикует workflow «Твоя напоминалка · Android» в артефакте `TvoyaNapominalka-debug.apk`.

### Настройки и копии в версии 1.2

Шестерёнка в календаре открывает настройки. Выберите светлую, тёмную или системную тему. Предварительное уведомление можно отключить или выставить за 5, 10, 15, 30 минут, час, два часа или сутки. Сигнал в момент начала включается отдельно. Общий переключатель отключает оба. Настройки оформления и уведомлений задаются отдельно на каждом телефоне.

Чтобы перенести данные без регистрации, выберите «Сохранить в файл». Android предложит выбрать папку, в том числе в Google Диске, если он установлен. На другом устройстве нажмите «Восстановить из файла». Файл содержит личные названия событий, заметки и отметки выполнения. Храните его в своей папке.

Для автоматической синхронизации нажмите «Подключить Google Диск» и подтвердите выбранный аккаунт. Приложение объединяет события, галочки по датам и свои цвета с закрытой папкой приложения в Диске. Синхронизация запрашивается после правок, при возвращении в приложение и периодически в фоне, когда доступна сеть. В настройках можно запустить её сразу и увидеть время последнего успеха. При конфликте одной записи сохраняется более поздняя правка. Удаления также переносятся. Передача идёт напрямую между телефоном и Google, токены доступа хранятся в памяти на время запроса.

### Подключение Google Диска для сборки

1. В своём проекте Google Cloud включите [Google Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com).
2. В Google Auth Platform заполните Branding и Audience. Для проверки внешнего приложения в режиме Testing добавьте адреса тестовых аккаунтов. В Data Access укажите область `https://www.googleapis.com/auth/drive.appdata`. [Области доступа Drive](https://developers.google.com/workspace/drive/api/guides/api-specific-auth)
3. В [Clients](https://console.cloud.google.com/auth/clients) создайте клиент типа Android. Пакет приложения — `com.kersorus.reminder`. SHA-1 постоянной подписи GitHub APK — `DA:9B:6F:AD:D0:0D:9D:A6:54:AF:4C:B0:85:CE:1B:17:00:C9:E2:F1`. Для установки из Google Play зарегистрируйте второй Android-клиент в том же проекте с SHA-1 сертификата **app signing** из Play Console. Сервисы Google определяют клиента по пакету и подписи установленного APK. [Настройка авторизации Android](https://developer.android.com/identity/authorization)
4. На двух телефонах подключите один тестовый аккаунт. Создайте событие на первом, отметьте его на втором, проверьте изменения после работы офлайн и синхронизируйте оба телефона. Время последней синхронизации отображается после ответа Диска.

После отключения Google на телефоне остаётся локальный календарь. Для удаления облачной копии отключите синхронизацию на всех устройствах, затем в веб-версии Google Диска откройте «Настройки» → «Управление приложениями» и удалите скрытые данные «Твоей напоминалки».

### Перед публикацией в Google Play

- Actions собирает установочный APK для тестирования и неподписанный release App Bundle с target API 36. Для загрузки в Play подпишите AAB собственным upload key и включите Play App Signing. [Подпись Android](https://developer.android.com/studio/publish/app-signing)
- Подготовьте публичную страницу политики конфиденциальности для «Твоей напоминалки» с контактным адресом, описанием локальных данных, выбранного аккаунта, передачи в Диск, экспорта и удаления. В Play Console заполните Data safety, анкету о рекламе, возрастной рейтинг и декларацию Health apps с учётом напоминаний о лекарствах. Укажите назначение точных уведомлений календаря. [Подготовка приложения к проверке](https://support.google.com/googleplay/android-developer/answer/9859455) · [Health apps](https://support.google.com/googleplay/android-developer/answer/14738291) · [Точные уведомления](https://support.google.com/googleplay/android-developer/answer/16558241)
- Для личных аккаунтов разработчика, созданных после 13 ноября 2023 года, перед запросом доступа в production предусмотрено закрытое тестирование с минимум 12 участниками, непрерывно подключёнными 14 дней. [Требования к тестированию](https://support.google.com/googleplay/android-developer/answer/14151465)
- Для добровольной поддержки автора в сборке предусмотрен один пункт в настройках. Его включает HTTPS-ссылка в переменной репозитория `REMINDER_SUPPORT_URL` или одноимённой переменной окружения при локальной сборке. Учитывайте правила прямых чаевых в Google Play, в частности зачисление 100% автору и отсутствие цифровых привилегий за перевод. [Правила платежей](https://support.google.com/googleplay/android-developer/answer/10281818)

### Перенос событий из GitHub APK 1.0

Начиная с 1.1 GitHub подписывает APK постоянным ключом приложения. Для установленной 1.0 из GitHub нужен разовый перенос из-за смены подписи. Для переноса подключите телефон с включённой отладкой по USB к компьютеру с Python 3.9+ и Android Platform Tools. Подтвердите доступ компьютера к телефону. Команды выполняются из корня репозитория.

1. Пока на телефоне установлена 1.0, выполните `python3 reminder/tools/transfer_v1.py backup reminders-1.0.sqlite`. Утилита проверит базу и выведет количество событий и отметок.
2. После успешного копирования и сверки количества удалите 1.0 на телефоне, установите APK 1.1 и оставьте новый календарь пустым.
3. Выполните `python3 reminder/tools/transfer_v1.py restore reminders-1.0.sqlite`. Календарь откроется с перенесёнными событиями. Разрешите уведомления для новой установки.

В копии хранятся личные события. Сохраните её у себя до проверки переноса. Последующие GitHub APK с тем же ключом устанавливаются как обычные обновления. Для воспроизведения подписи локально Gradle читает отдельный `reminder/.signing/reminder-debug.keystore` или путь из параметра `-PreminderSigningStore`. Ключ для Actions хранится в секрете репозитория `REMINDER_DEBUG_KEYSTORE_B64`.

<details>
<summary>Иконка приложения</summary>

[Изображение для адаптивной иконки](reminder/src/main/res/drawable-nodpi/calendar_art.png) создано встроенным ImageGen по этому запросу.

> Square Android launcher icon. A bold little ivory paper calendar with two dark plum binding tabs and one oversized vermilion check mark, on a perfectly solid pale apricot background. Clean screen-printed shapes, crisp silhouette, warm and cheerful. Center the entire mark inside the middle 55% of the square for adaptive masking. No text, numbers, border, outer tile, gradients or cast shadows.

</details>

## Остальные приложения

Приложения для учёта рабочего времени, смен и ориентировочного расчёта зарплаты.

В репозитории находятся:

- Android-приложение с вариантами `timecalendar` и `warehouse`;
- устанавливаемая PWA в каталоге `web`;
- Cloudflare Worker защищённой синхронизации в каталоге `server`.

## Синхронизация

PWA всегда сохраняет рабочую копию локально и продолжает работать без интернета. После подключения Google резервная копия хранится в закрытом пространстве `appDataFolder` Google Drive.

```text
PWA ── Google Identity Services ── одноразовый OAuth code
 │                                      │
 └──────── Cloudflare Worker ◄──────────┘
                 │           │
        Durable Objects     Google Drive appDataFolder
```

Браузер не получает Google access token или refresh token. Одноразовый код передаётся Worker, refresh token шифруется AES-256-GCM и хранится в SQLite-backed Durable Object пользователя. На устройстве остаётся только случайный ключ серверной сессии.

Для каждого Google-аккаунта используется отдельный Durable Object. Все операции синхронизации одного аккаунта выполняются последовательно, поэтому одновременные записи с нескольких устройств не конфликтуют на уровне сервера.

При объединении независимо сравниваются:

- настройки расчёта;
- параметры графика;
- каждая смена по дате;
- отметки об удалении смен.

Если локальные данные изменились во время сетевого запроса, устаревший ответ не применяется и синхронизация повторяется. Новый телефон с настройками по умолчанию сначала загружает облачную копию и не может затереть её пустыми данными.

## Структура

```text
app/                         Android-код и ресурсы
web/
  app.js                     запуск PWA и единая точка изменения состояния
  storage.js                 IndexedDB, импорт и экспорт JSON
  migration.js               проверка и миграция старых форматов
  google_auth.js             GIS popup code flow и серверная сессия
  drive_api.js               запросы к API синхронизации
  drive_sync.js              локальные версии записей и подготовка снимка
  cloud_manager.js           автосинхронизация и обработка состояний
  cloud_ui.js                интерфейс подключения и управления копией
  privacy.html               политика конфиденциальности
  terms.html                 условия использования
server/
  src/index.js               HTTP API, CORS, OAuth code exchange и маршрутизация
  src/user-state.js          пользователь, refresh token и последовательная синхронизация
  src/session-state.js       серверная сессия устройства и автоматическое истечение
  src/google-oauth.js        обмен, проверка и обновление Google-токенов
  src/google-drive.js        операции с закрытой папкой Google Drive
  src/cloud-record.js        модель данных и разрешение конфликтов
  src/crypto.js              AES-GCM и хеширование ключей сессий
  wrangler.jsonc             конфигурация Worker и Durable Objects
  test/                      тесты миграции, конфликтов, OAuth и шифрования
.github/workflows/
  cloud.yml                  проверки frontend и Worker
  pages.yml                  публикация каталога web в GitHub Pages
```

## Публичная конфигурация PWA

`web/config.js`:

```js
window.LAS_CONFIG = Object.freeze({
  API_BASE_URL: "https://las-calendar-sync.example.workers.dev",
  GOOGLE_CLIENT_ID: "446294536354-ako75ioe9j7ssjpulsr6g0996ftifmr1.apps.googleusercontent.com",
  CLOUD_SCHEMA_VERSION: 3,
  AUTO_SYNC_DEBOUNCE_MS: 1200,
});
```

`GOOGLE_CLIENT_ID` не является секретом. Google Client Secret и ключ шифрования в `web` добавлять нельзя.

Для OAuth-клиента типа **Web application** Authorized JavaScript origin должен быть:

```text
https://kersorus.github.io
```

Для GIS Popup Code Model отдельный OAuth redirect URI не требуется. Worker при обмене кода использует точный origin страницы.

## Развёртывание Cloudflare Worker

Worker публикуется из каталога `server`. В Cloudflare Workers Builds укажите:

```text
Root directory: server
Deploy command: npx wrangler deploy
```

`wrangler.jsonc` уже содержит Client ID, разрешённый origin и декларативные `exports` для двух SQLite-backed Durable Object-классов.

После первого развёртывания добавьте в настройках Worker два секрета:

```text
GOOGLE_CLIENT_SECRET
TOKEN_ENCRYPTION_KEY
```

`TOKEN_ENCRYPTION_KEY` — Base64-строка из 32 случайных байт. После появления пользователей этот секрет нельзя менять: старые refresh token зашифрованы прежним ключом.

Полученный адрес `*.workers.dev` укажите в `web/config.js`, затем отправьте изменение в `main`.

## Управление данными

- **Отключить устройство** — удаляет только сессию текущего браузера.
- **Отозвать доступ** — удаляет refresh token и завершает сессии на всех устройствах; резервная копия остаётся в Drive.
- **Удалить облачную копию** — удаляет файлы приложения из `appDataFolder`, refresh token и все серверные сессии. Локальная база текущего устройства сохраняется.

Для важных данных дополнительно используйте ручной экспорт JSON.

## Проверки

```bash
cd server
npm install --no-audit --no-fund
npm run check
npm test

cd ..
find web -type f -name '*.js' -print0 | xargs -0 -n1 node --check
```

Android-сборка:

```bash
./gradlew assembleTimecalendarDebug assembleWarehouseDebug
```
