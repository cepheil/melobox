// Melobox for Windows. The window speaks English, Russian when Windows is in Russian.
import "./style.css";
import logo from "../../../site/assets/logo.svg";
import {
  Storages, Usage, Connect, Disconnect, SetMain, RenameStorage, SetLimit, PhoneQR, YandexPhoneReady, Unfinished, DiscardUnfinished, ChooseFolder, Scan,
  Start, Progress, Pause, Resume, Stop, RetryFailed,
  Sources, ChooseMusicFolder, BuildCollection, UploadTracks, ForgetCollection, ImportSpotify, RemovePlaylist, CreatePlaylist, RenamePlaylist, ExportM3U8,
  YandexAvailable, StartYandex, WaitYandex, CancelYandex, PhoneQRMicrosoft, StartYandexPhone, WaitYandexPhone, GoogleAvailable, SignInGoogle, MicrosoftAvailable, SignInMicrosoft, CancelSignIn,
} from "../wailsjs/go/main/App";
import { EventsOn, BrowserOpenURL, ClipboardSetText } from "../wailsjs/runtime/runtime";

const ru = (navigator.language || "").toLowerCase().startsWith("ru");
// plural(5, ["песня", "песни", "песен"]) → "песен"
const plural = (n, f) => { const a = n % 10, b = n % 100; return f[a === 1 && b !== 11 ? 0 : a >= 2 && a <= 4 && (b < 12 || b > 14) ? 1 : 2]; };
const T = ru ? {
  toTop: "Наверх", pickAll: "Выбрать все", pickAlbum: "Выбрать весь альбом", pickArtist: "Выбрать все треки исполнителя",
  upload: "Загрузка", cloud: "Хранилища", phone: "QR для телефона", playlists: "Плейлисты", soon: "скоро",
  // storages
  stLead: "Музыка может лежать в нескольких хранилищах сразу: коллекция и телефон видят их вместе. Основное (★) хранит плейлисты, и новые папки по умолчанию загружаются в него.",
  stMain: "★ Основное · здесь плейлисты", stMakeMain: "Сделать основным", stEdit: "Изменить ключ", stRename: "Переименовать", stOff: "Отключить",
  stAdd: "+ Добавить хранилище", stAddTitle: "Добавить хранилище", stS3Sub: "Cloudflare R2, Backblaze B2, Yandex Object Storage, Wasabi…", stDriveSub: "Вход через аккаунт",
  stUsed: (u, q) => q ? `${u} из ${q}` : `занято ${u}`, stFree: (f) => `свободно ${f}`, stFiles: (n) => `файлов: ${n}`, stDrive: (u) => `на всём диске занято ${u}`,
  stLimit: "Лимит, ГБ", stLimitTip: "S3-хранилища не сообщают свой объём. 10 ГБ — бесплатный объём R2 и B2; программа предупредит, если загрузка не влезет. 0 — без лимита.",
  stMoveTitle: (b) => `Сделать «${b}» основным?`, stMoveNote: (a, b) => `Новые папки по умолчанию пойдут в «${b}», а плейлисты (Melobox/collection.json) переедут из «${a}» в «${b}». Телефоны увидят их после обновления, если подключены к «${b}».`,
  stOffTitle: (b) => `Отключить «${b}»?`, stOffNote: "Файлы в хранилище останутся, но пропадут из коллекции и с телефона, пока его не подключить снова. Телефонам понадобится новый QR.",
  stMainOff: "Основное хранилище нельзя отключить, пока есть другие: сначала сделайте основным другое.",
  stNameLabel: "Название", stNamePh: "например, B2", stRenameTitle: "Название хранилища",
  stFile: "В основном хранилище программа держит Melobox/collection.json — плейлисты. Телефон берёт их оттуда.",
  stNone: "Хранилищ пока нет. Добавьте первое — туда программа будет загружать музыку.",
  upTo: "Куда", upNoFit: (n, u, f) => `В «${n}» свободно ${f}, а загрузить нужно ${u}. Выберите другое хранилище или загрузите часть папки.`,
  copies: (n, b) => `${n} ${plural(n, ["трек лежит", "трека лежат", "треков лежат"])} сразу в нескольких хранилищах · ${b} занято дважды`, copiesShow: "Показать", copiesAll: "Все треки",
  copyHint: "Этот трек лежит в нескольких хранилищах. Телефон играет его из первого, остальные копии только занимают место.",
  // phone QR of the collection
  pqLead: "Один QR подключает к телефону всю коллекцию: все хранилища сразу, только на чтение. Его можно показать и телефону члена семьи — ваша музыка появится в его библиотеке рядом с его собственной.",
  pqName: "Название коллекции", pqNamePh: "например, Моя музыка", pqNameTip: "Так коллекцию увидят на телефоне; первая буква станет её значком на чужом телефоне.",
  pqRo: "Ключ только на чтение для этого бакета", pqKeySaved: "✓ Ключ на чтение сохранён", pqKeyReplace: "Заменить", pqYdOk: "✓ Доступ на чтение подтверждён", pqYdBtn: "Подтвердить в Яндексе",
  pqYdHow: "Для телефона Яндекс выдаст отдельный доступ только на чтение (около года).",
  pqOd: "OneDrive не помещается в общий QR (у Microsoft длинный токен): для него отдельный QR той же коллекции — отсканируйте оба.", pqOdBtn: "QR для OneDrive",
  pqKeep: "Ключи на чтение и доступ Яндекса для телефона программа запоминает (зашифрованными, как и остальные ключи) — в следующий раз вводить их не нужно. Добавили хранилище — сделайте новый QR.",
  pqNeedYd: "Сначала подтвердите доступ к Яндекс Диску для телефона.", pqNone: "Сначала подключите хранилище на вкладке «Хранилища».",
  pqDense: "QR получился плотным: если телефон его не читает, увеличьте окно.",
  // collection
  collection: "Коллекция",
  colLead: "Все ваши музыкальные файлы в одном списке: с компьютера и из облака. Видно, что где лежит.",
  srcTitle: "Откуда собрать коллекцию",
  srcLead: "Программа прочитает теги файлов в папке на компьютере и в облаке и сложит всё в один список. Один и тот же файл в двух местах станет одной строкой.",
  srcPc: "Папка на компьютере", srcCloud: "Облако", notChosen: "не выбрана", chooseFolder: "Выбрать папку", changeFolder: "Изменить",
  cloudOn: "подключено", cloudOff: "не подключено", toCloud2: "Подключить",
  build: "Собрать коллекцию", rebuild: "Обновить", building: "Собираю коллекцию…",
  listing: "Читаю список файлов…", reading: (d, t) => `Читаю теги: ${d} из ${t}`, readingNote: "Каждый файл читается один раз: в следующий раз будет быстро.",
  sources: "Источники", files: (n) => `файлов: ${n}`, addPl: "+ Добавить плейлисты",
  total: (n, a) => `Треков в коллекции: ${n} · на телефоне можно слушать ${a}`,
  all: "Все", cat: { both: "Облако и ПК", cloud: "Только в облаке", pc: "Только на ПК", none: "Нет файла" },
  catHint: { both: "Есть в облаке и на компьютере.", cloud: "Есть в облаке, на компьютере нет. Телефон его играет.", pc: "Лежит на компьютере, но не загружен в облако: телефон его не видит.", none: "Трек есть в плейлисте, но файла нет ни в облаке, ни на компьютере." },
  plLead: "Плейлисты из Spotify и других сервисов. Каждая песня ищется в вашей коллекции: видно, где она лежит и чего не хватает.",
  plEmpty: "Плейлистов пока нет. Добавьте их из Spotify — позже появятся M3U, CSV и плагины для других сервисов.",
  needColl: "Песни плейлистов ищутся в коллекции, поэтому сначала её нужно собрать.", openColl: "Открыть коллекцию",
  allPl: "Все плейлисты", songs: (n) => `${n} ${plural(n, ["песня", "песни", "песен"])}`,
  nPhone: (n) => `${n} на телефоне`, nPc: (n) => `${n} только на ПК`, nNone: (n) => `${n} нет в коллекции`,
  plPhone: (a, b) => `На телефоне можно послушать ${a} из ${b}.`,
  plPcOnly: (n) => `${n} ${plural(n, ["песня есть", "песни есть", "песен есть"])} только на компьютере — телефон ${n === 1 ? "её" : "их"} не видит.`,
  plUpAll: (n) => `Загрузить ${n} в облако`,
  plNone: (n) => `${n} ${plural(n, ["песни", "песен", "песен"])} нет в коллекции — на телефоне ${n === 1 ? "она будет серой" : "они будут серыми"}. Кнопка «Найти» подскажет, где взять.`,
  plUnsure: (n) => `Под вопросом: ${n}. Название совпало без слов версии (Remastered, Live…). Нажмите на песню, чтобы сравнить.`,
  legend: "☁ — в облаке, играет на телефоне · 💻 — на компьютере",
  hInColl: "В коллекции", findBtn: "Найти", inCloud: "В облаке: играет на телефоне", onPc: "На компьютере",
  upAllPc: (n) => `Загрузить все ${n} в облако`,
  open: "Открыть", wholeColl: "Вся коллекция", plShownHint: "Новый плейлист из треков, которые сейчас показаны, в том же порядке",
  plFromAlbum: "Плейлист из альбома", plFromArtist: "Плейлист из исполнителя", plFromAll: "Плейлист из всей коллекции",
  plFromShown: (n) => `Плейлист из показанных (${n})`, plFromPicked: "Плейлист из выбранных",
  hTracks: "Треков", hPhone: "В облаке", hPhoneTip: "Сколько треков уже в облаке: только их можно слушать на телефоне.", madeOn: (d) => `создан ${d}`, importedOn: (d) => `импортирован ${d}`,
  hm: (h, m) => `${h} ч ${m} мин`, mOnly: (m) => `${m} мин`,
  plMakeHint: "Свой плейлист собирается в «Коллекции»: из альбома, исполнителя, выбранных треков или всей коллекции.",
  mExport: "Сохранить как M3U8…", exported: (p, a, b) => `Сохранено: ${p}` + (a < b ? ` · с файлами ${a} из ${b}: остальных нет на компьютере (в файле они остались комментариями).` : ""),
  mOpen: "Открыть", mProps: "Свойства", mRename: "Переименовать", mReimport: "Импортировать заново", mRemove: "Убрать плейлист", mMore: "Ещё",
  showMissing: "Показать их", stPhone: "На телефоне", stNone: "Нет в коллекции", findPl: "Найти в плейлисте",
  srcColl: "Из коллекции", srcCollSub: "Альбом, исполнитель, выбранные треки или вся коллекция",
  plNameLabel: "Название", cancel: "Отмена", close: "Закрыть", create: "Создать", rename: "Переименовать",
  newPl: "Новый плейлист", newPlNote: (n) => `Треков: ${n}. Плейлист появится в «Плейлистах» и на телефоне.`,
  createdMsg: (n) => `Плейлист «${n}» создан.`, fromCollMsg: "Выберите альбом, исполнителя или отметьте треки — и нажмите «＋ Плейлист…».",
  pSource: "Источник", pMade: "Создан", pImported: "Импортирован", pSongs: "Песен", pLength: "Длительность", pSize: "Размер файлов", pCloud: "Хранится",
  rmTitle: (n) => `Убрать плейлист «${n}»?`, rmNote: "Файлы музыки не удаляются. Плейлист пропадёт и с телефона.", rmOk: "Убрать",
  removedMsg: (n) => `Плейлист «${n}» убран.`, noName: "Введите название.",
  vPlaylists: "Плейлисты", dPl: "В плейлистах", whereGet: "где взять", whereHint: "Поискать на Bandcamp: там музыку продают файлами без защиты. Позже здесь появятся плагины других сервисов.",
  unsure: "Совпало без слов версии (Remastered, Radio Edit…): проверьте, та ли это запись.", inPl: "в плейлисте",
  liked: "Любимые треки",
  addPlTitle: "Добавить плейлисты", addPlLead: "Плейлисты добавляются поверх коллекции: каждый трек ищется среди ваших файлов. Чего нет — видно как «Нет файла».",
  srcSpotify: "Spotify", srcSpotifySub: "Архив «Данные аккаунта»", srcFile: "M3U, CSV, текст", srcFileSub: "Скоро", srcMore: "Другие сервисы", srcMoreSub: "позже — через плагины",
  spTitle: "Импорт из Spotify", spSteps: [
    "Откройте <a href=\"#\" data-act=\"spPrivacy\">spotify.com → Аккаунт → Конфиденциальность</a>.",
    "Внизу, в «Скачать свои данные», отметьте <b>Данные аккаунта</b> и нажмите «Запросить данные».",
    "Подтвердите запрос в письме. Архив придёт на почту, обычно в течение нескольких дней.",
    "Перетащите архив <span class=mono>my_spotify_data.zip</span> сюда — распаковывать не нужно."],
  spDrop: "Перетащите архив Spotify", spChoose: "Выбрать файл", importing: "Читаю плейлисты…",
  spNote: "Из архива читаются только плейлисты и «Любимые треки». Остальное (история, данные профиля) программа не открывает и никуда не отправляет. Новый импорт заменяет прошлый импорт из Spotify.",
  noPlaylists: "В этом файле нет плейлистов Spotify. Нужен архив «Данные аккаунта» (my_spotify_data.zip) или файл Playlist1.json из него.",
  back: "Назад", synced: "☁ Коллекция сохранена в облаке", syncedSub: "Плейлисты лежат в основном хранилище рядом с музыкой (Melobox/collection.json) и сохраняются сами после каждого изменения. Телефон берёт их оттуда.",
  local: "Плейлисты сохранены на этом компьютере. Подключите облако, чтобы они появились на телефоне.", saveErr: (e) => `Не получилось сохранить коллекцию в облако: ${e}`,
  vTracks: "Треки", vAlbums: "Альбомы", vArtists: "Исполнители", find: "Найти трек, альбом или исполнителя",
  hTitle: "Трек", hArtist: "Исполнитель", hAlbum: "Альбом", hWhere: "Где",
  upOne: "↑ в облако", differs: "В облаке файл другого размера: его перетегировали на одной из сторон.", srcEdit: "Источники",
  dPc: "На компьютере", dCloud: "В облаке", no: "нет",
  nothingFound: "Ничего не найдено.",
  sel: (n) => `Выбрано: ${n}`, selUp: (n) => `не в облаке: ${n}`, upSel: "Загрузить…", upToTitle: (n, b) => `Куда загрузить ${n} · ${b}?`, upToUnknown: "объём неизвестен", upToNoFit: "не влезет", clearSel: "Снять выбор",
  more: (n) => `… и ещё ${n}: уточните поиск или фильтр`,
  tracksN: (n) => `${n} тр.`, haveN: (a, b) => a === b ? `все ${b}` : a ? `${a} из ${b}` : "нет, только на ПК",
  unreadable: (n) => `Файлов без читаемых тегов: ${n} — названия взяты из имён файлов.`,
  noSources: "Выберите папку с музыкой или подключите облако.",
  // cloud
  cloudTitle: "Хранилища",
  cloudLead: "Ключ с правом записи нужен только этой программе: она загружает музыку в ваш бакет. Телефону он не нужен — для него отдельный ключ только на чтение (вкладка «QR для телефона»).",
  address: "Адрес S3 или Account ID",
  bucket: "Бакет", key: "Access Key ID", secret: "Secret Access Key", secretKept: "сохранён — оставьте пустым, чтобы не менять",
  // Grey examples inside the fields and the "?" explanations.
  guide: "Как создать бакет и ключи — пошаговая инструкция", guideUrl: "https://melobox.app/ru/r2",
  phAddress: "https://<Account ID>.r2.cloudflarestorage.com", phBucket: "например, music",
  phKey: "32 символа: 0–9 и a–f", phSecret: "64 символа: 0–9 и a–f", phName: "например, Моя музыка",
  tipAddress: "Адрес вашего хранилища R2. Cloudflare → R2 → справа «Account Details» → S3 API. Можно вставить и просто Account ID (32 символа). Если адрес заканчивается на /имя-бакета, поле «Бакет» заполнится само. Другие S3-совместимые хранилища тоже подходят: Backblaze B2 (https://s3.<регион>.backblazeb2.com), Yandex Object Storage (https://storage.yandexcloud.net), Wasabi, Hetzner, Selectel — вставьте их S3-адрес.",
  storage: "Хранилище", storageOther: "S3-совместимое", region: "регион",
  kindS3: "S3-хранилище (R2, B2…)", kindYd: "Яндекс Диск",
  ydLead: "Музыка может лежать прямо на вашем Яндекс Диске: 5 ГБ бесплатно, больше — по подписке Яндекс 360. Аудиофайлы, которые уже есть на Диске, сразу появятся в коллекции.",
  ydHow: "Программа видит все аудиофайлы на Диске. Загрузка кладёт файлы в папку с именем перетащенной папки (D:\\Music\\… → «Music/…» на Диске).",
  ydSignIn: "Войти через Яндекс", ydType: "Код для Яндекса:", ydPage: "Откройте эту страницу в браузере, где вы вошли в нужный аккаунт Яндекса, и введите код:", ydWaiting: "Жду, пока вы введёте код и разрешите доступ…",
  ydRememberSub: "Токен доступа хранится в зашифрованном виде, пароль от Яндекса программа не видит.",
  ydConnected: (l) => `Подключён Яндекс Диск ${l}`, ydMusic: "Аудио и картинки на Диске", ydForget: "Выйти из Яндекса",
  ydNotBuilt: "В этой сборке вход в Яндекс не настроен: программе нужна регистрация в Яндекс OAuth.",
  kindGd: "Google Диск",
  kindOd: "OneDrive",
  browserWaiting: "Откройте ссылку в браузере, где вы вошли в нужный аккаунт, и разрешите доступ — потом вернитесь сюда.", copyCode: "Скопировать код", signAgain: "Отменить вход", copyLink: "Скопировать ссылку", copied: "Скопировано ✓", openDefault: "Открыть в браузере по умолчанию", linkWait: "Готовлю ссылку…",
  tokenSub: "Токен доступа хранится в зашифрованном виде, пароль программа не видит.",
  gd: {
    lead: "Музыка может лежать на вашем Google Диске: 15 ГБ бесплатно (общие с Gmail и Фото), больше — по подписке Google One.",
    how: "Программа видит только то, что загрузила сама: всё лежит в папке «Melobox» на Диске. Файлы, которые вы положили на Диск раньше, ей не видны — так Google разрешает доступ без проверки программы.",
    signIn: "Войти через Google", connected: (l) => `Подключён Google Диск ${l}`, music: "Файлы в папке Melobox", forget: "Выйти из Google",
    notBuilt: "В этой сборке вход в Google не настроен: программе нужна регистрация в Google Cloud.",
  },
  od: {
    lead: "Музыка может лежать в вашем OneDrive: 5 ГБ бесплатно, 100 ГБ и больше — по подписке Microsoft 365. Аудиофайлы, которые уже есть в OneDrive, сразу появятся в коллекции.",
    how: "Программа видит все аудиофайлы в OneDrive. Загрузка кладёт файлы в папку с именем перетащенной папки (D:\\Music\\… → «Music/…»).",
    signIn: "Войти через Microsoft", connected: (l) => `Подключён OneDrive (${l})`, music: "Аудио и картинки в OneDrive", forget: "Выйти из Microsoft",
    notBuilt: "В этой сборке вход в Microsoft не настроен: программе нужна регистрация в Microsoft Entra.",
  },
  signDenied: "Доступ не разрешён на странице входа.", signExpired: "Не дождался входа — попробуйте ещё раз.",
  ydDenied: "Доступ не разрешён на странице Яндекса.", ydNoDisk: "У этого аккаунта Яндекса нет Диска. Так бывает с аккаунтом, заведённым на другую почту без логина Яндекса. Откройте disk.yandex.ru и завершите регистрацию аккаунта или войдите другим аккаунтом.", ydExpired: "Код устарел — войдите ещё раз.",
  tipBucket: "Бакет — это «папка» верхнего уровня в R2, куда кладётся музыка. Его имя — в Cloudflare → R2 → список бакетов, а в списке ключей (API Tokens) — в колонке «Applied to». Не путайте с «Token name»: это имя ключа, сюда оно не подходит. Нет бакета — создайте: R2 → Create bucket.",
  tipKey: "Идентификатор ключа доступа. Cloudflare → R2 → Manage API tokens → Create API token. Показывается после создания, 32 символа. У других хранилищ ключ выглядит иначе (у B2 — keyID, у Яндекса — идентификатор статического ключа).",
  tipKeyWrite: "Для этой программы нужен ключ с правом «Object Read & Write» на ваш бакет: R2 → Manage API tokens → Create API token → Permissions: Object Read & Write.",
  tipKeyRead: "Для телефона нужен ключ с правом «Object Read only»: телефон ничего не удаляет и не меняет в облаке.",
  tipSecret: "Секретная часть ключа (у R2 — 64 символа). Cloudflare показывает её только один раз — сразу после создания ключа. Потеряли — создайте ключ заново.",
  tipName: "Подпись коллекции на телефоне, чтобы отличать её, если облаков несколько. Можно оставить пустым.",
  remember: "Запомнить на этом компьютере",
  rememberSub: "Секрет хранится зашифрованным средствами Windows (DPAPI) и расшифровывается только под вашей учётной записью.",
  check: "Проверить и сохранить", checking: "Проверяю…", forget: "Забыть ключ",
  connected: b => `Подключено: бакет «${b}», запись разрешена`,
  objects: "Файлов в бакете", used: "Занято", cost: "Хранение в месяц", free: "бесплатно (до 10 ГБ)",
  readOnly: "Этот ключ только на чтение — загрузка не получится. Создайте в Cloudflare (R2 → Manage API tokens) ключ с правом «Object Read & Write» для этого бакета.",
  // upload
  upTitle: "Загрузка в облако",
  upLead: "Перетащите папку с музыкой — программа сравнит её с бакетом и загрузит только новое. Телефон увидит треки после синхронизации.",
  noCloud: "Сначала подключите облако", noCloudSub: "Укажите бакет и ключ с правом записи на вкладке «Хранилища».", toCloud: "Открыть «Хранилища»",
  drop: "Перетащите папку с музыкой", or: "или", choose: "Выбрать папку",
  dropHint: "FLAC, ALAC, MP3, AAC, Ogg, Opus, WAV и обложки папок (cover.jpg, folder.jpg). Остальные файлы пропускаются.",
  dropFile: "Перетащите папку, а не файлы.",
  scanning: "Сравниваю с облаком…",
  folder: "Папка", asKey: "Попадёт в облако как",
  sNew: "новых", sChg: "изменились", sOk: "уже в облаке", sAll: "файлов",
  fAll: "Все", fNew: "Новые", fChg: "Изменились", fOk: "В облаке",
  start: (n, size) => `Загрузить ${n} · ${size}`, other: "Другая папка", nothing: "Всё уже в облаке — загружать нечего.",
  chgNote: "«Изменились» — тот же путь, другой размер (например, перетегировали). Загрузятся поверх старых. Из облака программа ничего не удаляет.",
  more: n => `… и ещё ${n}`,
  uploading: "Загружается", paused: "Пауза", pause: "Пауза", resume: "Продолжить", stop: "Остановить",
  left: "осталось", now: "Сейчас",
  done: "Готово: всё загружено",
  doneSub: "Телефон подхватит новые треки при следующей синхронизации облака (Melobox → Настройки → Облако → Обновить).",
  stoppedMsg: "Загрузка остановлена. Уже загруженные файлы остались в облаке.",
  failedN: n => `Не загрузились: ${n}`, retry: "Повторить",
  resumeAsk: f => `В прошлый раз загрузка папки ${f} не закончилась. Продолжить? Уже загруженное не пойдёт заново.`,
  resumeYes: "Продолжить", resumeNo: "Забыть",
  stNew: "новый", stChg: "изменён", stOk: "в облаке",
  min: "мин", sec: "с", mbps: "МБ/с",
  // phone
  title: "Подключить телефон",
  pqBucket: "Или бакет S3 с ключом только на чтение",
  pq: {
    yadisk: { title: (a) => `Яндекс Диск ${a}`, how: "Для телефона Яндекс выдаст отдельный доступ <b>только на чтение</b>. Нажмите «Показать QR», введите код на странице Яндекса и разрешите доступ — QR появится справа.",
      note: "Токен на чтение действует около года, потом создайте новый QR." },
    gdrive: { title: (a) => `Google Диск ${a}`, how: "Google не умеет выдавать доступ только на чтение к папке Melobox, поэтому телефон получит доступ этой программы. В приложении на телефоне нет функций, которые что-то меняют или удаляют в облаке.",
      note: "Не показывайте этот QR посторонним. Забрать доступ можно в настройках аккаунта Google → «Сторонние приложения»." },
    onedrive: { title: (a) => `OneDrive (${a})`, how: "Для телефона Microsoft выдаст отдельный доступ <b>только на чтение</b>. Нажмите «Показать QR» и подтвердите доступ на странице Microsoft — QR появится справа.",
      note: "Забрать доступ можно в аккаунте Microsoft → «Конфиденциальность» → «Приложения и службы»." },
  },
  lead: "Вставьте ключ только на чтение — Melobox на телефоне отсканирует QR-код. Ключи никуда не отправляются и не сохраняются.",
  name: "Название коллекции (необязательно)",
  make: "Показать QR", clear: "Очистить", empty: "Здесь появится QR-код",
  scan: "Melobox → Настройки → Облако → Сканировать QR", copy: "Скопировать строку", copied: "Скопировано",
  warn: "Только ключ на чтение: ключ с правом записи телефону не нужен.",
} : {
  toTop: "Back to top", pickAll: "Select all", pickAlbum: "Select the whole album", pickArtist: "Select all of the artist's tracks",
  upload: "Upload", cloud: "Storages", phone: "Phone QR", playlists: "Playlists", soon: "soon",
  stLead: "The music can live in several storages at once: the collection and the phone see them together. The main one (★) keeps the playlists, and new folders go there by default.",
  stMain: "★ Main · keeps the playlists", stMakeMain: "Make main", stEdit: "Change the key", stRename: "Rename", stOff: "Disconnect",
  stAdd: "+ Add a storage", stAddTitle: "Add a storage", stS3Sub: "Cloudflare R2, Backblaze B2, Yandex Object Storage, Wasabi…", stDriveSub: "Sign in with the account",
  stUsed: (u, q) => q ? `${u} of ${q}` : `${u} used`, stFree: (f) => `${f} free`, stFiles: (n) => `${n} files`, stDrive: (u) => `${u} used on the whole drive`,
  stLimit: "Limit, GB", stLimitTip: "S3 storages don't tell their size. 10 GB is the free amount of R2 and B2; the program warns when an upload won't fit. 0 means no limit.",
  stMoveTitle: (b) => `Make “${b}” the main storage?`, stMoveNote: (a, b) => `New folders go to “${b}” by default, and the playlists (Melobox/collection.json) move from “${a}” to “${b}”. Phones see them after a refresh if they are connected to “${b}”.`,
  stOffTitle: (b) => `Disconnect “${b}”?`, stOffNote: "Its files stay, but leave the collection and the phone until you connect it again. Phones will need a new QR.",
  stMainOff: "The main storage can't be disconnected while there are others: make another one main first.",
  stNameLabel: "Name", stNamePh: "e.g. B2", stRenameTitle: "Storage name",
  stFile: "The program keeps Melobox/collection.json, the playlists, in the main storage. The phone reads them there.",
  stNone: "No storages yet. Add the first one: the program uploads the music there.",
  upTo: "To", upNoFit: (n, u, f) => `“${n}” has ${f} free, but ${u} is to be uploaded. Choose another storage or upload part of the folder.`,
  copies: (n, b) => `${n} ${n === 1 ? "track is" : "tracks are"} in more than one storage · ${b} used twice`, copiesShow: "Show", copiesAll: "All tracks",
  copyHint: "This track is in more than one storage. The phone plays it from the first; the other copies only take space.",
  pqLead: "One QR connects your whole collection to a phone: every storage at once, read-only. You can show it to a family member's phone too: your music joins their library next to their own.",
  pqName: "Collection name", pqNamePh: "e.g. My music", pqNameTip: "That's how the phone shows it; its first letter becomes the collection's badge on someone else's phone.",
  pqRo: "A read-only key for this bucket", pqKeySaved: "✓ The read-only key is saved", pqKeyReplace: "Replace", pqYdOk: "✓ Read access confirmed", pqYdBtn: "Confirm with Yandex",
  pqYdHow: "Yandex gives the phone separate read-only access (for about a year).",
  pqOd: "OneDrive doesn't fit in the shared QR (Microsoft's token is long): it gets a QR of its own in the same collection; scan both.", pqOdBtn: "QR for OneDrive",
  pqKeep: "The program remembers the phone's read-only keys and Yandex access (encrypted, like its other keys), so you don't type them again. Added a storage? Make a new QR.",
  pqNeedYd: "Confirm the phone's access to Yandex Disk first.", pqNone: "Connect a storage on the Storages tab first.",
  pqDense: "The QR is dense: if the phone can't read it, make the window bigger.",
  collection: "Collection",
  colLead: "All your music files in one list: from this computer and from the cloud. You see what is where.",
  srcTitle: "Where to build the collection from",
  srcLead: "The tags of the files in the folder on this computer and in the cloud are read into one list. The same file in both places becomes one row.",
  srcPc: "Folder on this computer", srcCloud: "Cloud", notChosen: "not chosen", chooseFolder: "Choose a folder", changeFolder: "Change",
  cloudOn: "connected", cloudOff: "not connected", toCloud2: "Connect",
  build: "Build the collection", rebuild: "Refresh", building: "Building the collection…",
  listing: "Listing files…", reading: (d, t) => `Reading tags: ${d} of ${t}`, readingNote: "Each file is read once: next time is fast.",
  sources: "Sources", files: (n) => `${n} files`, addPl: "+ Add playlists",
  total: (n, a) => `${n} tracks in the collection · ${a} playable on the phone`,
  all: "All", cat: { both: "Cloud and PC", cloud: "Cloud only", pc: "PC only", none: "No file" },
  catHint: { both: "In the cloud and on this computer.", cloud: "In the cloud, not on this computer. The phone plays it.", pc: "On this computer but not uploaded: the phone can't see it.", none: "In a playlist, but there's no file in the cloud or on this computer." },
  plLead: "Playlists from Spotify and other services. Every song is looked for in your collection: you see where it is and what's missing.",
  plEmpty: "No playlists yet. Add them from Spotify — M3U, CSV and plugins for other services come later.",
  needColl: "Playlist songs are looked for in the collection, so build it first.", openColl: "Open the collection",
  allPl: "All playlists", songs: (n) => `${n} ${n === 1 ? "song" : "songs"}`,
  nPhone: (n) => `${n} on the phone`, nPc: (n) => `${n} PC only`, nNone: (n) => `${n} not in the collection`,
  plPhone: (a, b) => `${a} of ${b} can be played on the phone.`,
  plPcOnly: (n) => `${n} ${n === 1 ? "song is" : "songs are"} only on this computer — the phone can't see ${n === 1 ? "it" : "them"}.`,
  plUpAll: (n) => `Upload ${n} to the cloud`,
  plNone: (n) => `${n} ${n === 1 ? "song isn't" : "songs aren't"} in the collection — greyed out on the phone. “Find” suggests where to get ${n === 1 ? "it" : "them"}.`,
  plUnsure: (n) => `Uncertain: ${n}. The title matched without version words (Remastered, Live…). Click a song to compare.`,
  legend: "☁ — in the cloud, plays on the phone · 💻 — on this computer",
  hInColl: "In the collection", findBtn: "Find", inCloud: "In the cloud: plays on the phone", onPc: "On this computer",
  upAllPc: (n) => `Upload all ${n} to the cloud`,
  open: "Open", wholeColl: "Whole collection", plShownHint: "A new playlist of the tracks shown now, in the same order",
  plFromAlbum: "Playlist of the album", plFromArtist: "Playlist of the artist", plFromAll: "Playlist of the whole collection",
  plFromShown: (n) => `Playlist of what is shown (${n})`, plFromPicked: "Playlist of the selected",
  hTracks: "Tracks", hPhone: "In the cloud", hPhoneTip: "How many tracks are in the cloud already: only those play on the phone.", madeOn: (d) => `made ${d}`, importedOn: (d) => `imported ${d}`,
  hm: (h, m) => `${h} h ${m} min`, mOnly: (m) => `${m} min`,
  plMakeHint: "Your own playlist is made in the Collection: from an album, an artist, the selected tracks or the whole collection.",
  mExport: "Save as M3U8…", exported: (p, a, b) => `Saved: ${p}` + (a < b ? ` · ${a} of ${b} with files: the rest aren't on this computer (kept as comments).` : ""),
  mOpen: "Open", mProps: "Properties", mRename: "Rename", mReimport: "Import again", mRemove: "Remove the playlist", mMore: "More",
  showMissing: "Show them", stPhone: "On the phone", stNone: "Not in the collection", findPl: "Find in the playlist",
  srcColl: "From the collection", srcCollSub: "An album, an artist, the selected tracks or the whole collection",
  plNameLabel: "Name", cancel: "Cancel", close: "Close", create: "Create", rename: "Rename",
  newPl: "New playlist", newPlNote: (n) => `${n} tracks. The playlist shows up in Playlists and on the phone.`,
  createdMsg: (n) => `Playlist “${n}” created.`, fromCollMsg: "Pick an album or an artist, or tick tracks, then click “＋ Playlist…”.",
  pSource: "Source", pMade: "Made", pImported: "Imported", pSongs: "Songs", pLength: "Length", pSize: "Files size", pCloud: "Stored",
  rmTitle: (n) => `Remove the playlist “${n}”?`, rmNote: "No music files are deleted. The playlist disappears from the phone too.", rmOk: "Remove",
  removedMsg: (n) => `Playlist “${n}” removed.`, noName: "Enter a name.",
  vPlaylists: "Playlists", dPl: "In playlists", whereGet: "where to get", whereHint: "Search Bandcamp: it sells music as DRM-free files. Plugins for other services will show up here later.",
  unsure: "Matched without version words (Remastered, Radio Edit…): check it's the right recording.", inPl: "in the playlist",
  liked: "Liked Songs",
  addPlTitle: "Add playlists", addPlLead: "Playlists go on top of the collection: every track is looked for among your files. What's missing shows as “No file”.",
  srcSpotify: "Spotify", srcSpotifySub: "The “Account data” archive", srcFile: "M3U, CSV, text", srcFileSub: "Soon", srcMore: "Other services", srcMoreSub: "later, through plugins",
  spTitle: "Import from Spotify", spSteps: [
    "Open <a href=\"#\" data-act=\"spPrivacy\">spotify.com → Account → Privacy</a>.",
    "At the bottom, under “Download your data”, tick <b>Account data</b> and click “Request data”.",
    "Confirm in the email. The archive arrives by email, usually within a few days.",
    "Drop <span class=mono>my_spotify_data.zip</span> here, no need to unpack it."],
  spDrop: "Drop the Spotify archive", spChoose: "Choose a file", importing: "Reading the playlists…",
  spNote: "Only the playlists and Liked Songs are read. Everything else (history, profile) is never opened or sent anywhere. A new import replaces the previous Spotify import.",
  noPlaylists: "No Spotify playlists in this file. It takes the “Account data” archive (my_spotify_data.zip) or its Playlist1.json.",
  back: "Back", synced: "☁ Collection saved in the cloud", syncedSub: "The playlists live in the main storage next to the music (Melobox/collection.json) and save themselves after every change. The phone takes them from there.",
  local: "The playlists are saved on this computer. Connect the cloud to see them on the phone.", saveErr: (e) => `Couldn't save the collection to the cloud: ${e}`,
  vTracks: "Tracks", vAlbums: "Albums", vArtists: "Artists", find: "Find a track, album or artist",
  hTitle: "Track", hArtist: "Artist", hAlbum: "Album", hWhere: "Where",
  upOne: "↑ to cloud", differs: "The file in the cloud has a different size: it was retagged on one side.", srcEdit: "Sources",
  dPc: "On this computer", dCloud: "In the cloud", no: "none",
  nothingFound: "Nothing found.",
  sel: (n) => `Selected: ${n}`, selUp: (n) => `not in the cloud: ${n}`, upSel: "Upload…", upToTitle: (n, b) => `Where to upload ${n} · ${b}?`, upToUnknown: "size unknown", upToNoFit: "won't fit", clearSel: "Clear",
  more: (n) => `… and ${n} more: narrow the search or filter`,
  tracksN: (n) => `${n} tr.`, haveN: (a, b) => a === b ? `all ${b}` : a ? `${a} of ${b}` : "none, PC only",
  unreadable: (n) => `Tags couldn't be read in ${n} files: their names come from the file names.`,
  noSources: "Choose the music folder or connect the cloud.",
  cloudTitle: "Storages",
  cloudLead: "Only this program needs a key that can write: it uploads the music to your bucket. The phone never gets it — it uses a separate read-only key (Phone QR tab).",
  address: "S3 address or Account ID",
  bucket: "Bucket", key: "Access Key ID", secret: "Secret Access Key", secretKept: "saved — leave empty to keep it",
  guide: "How to create the bucket and keys — step by step", guideUrl: "https://melobox.app/r2",
  phAddress: "https://<Account ID>.r2.cloudflarestorage.com", phBucket: "e.g. music",
  phKey: "32 characters: 0–9 and a–f", phSecret: "64 characters: 0–9 and a–f", phName: "e.g. My music",
  tipAddress: "Your R2 storage address. Cloudflare → R2 → “Account Details” on the right → S3 API. The Account ID alone (32 characters) works too. If the address ends with /bucket-name, the Bucket field fills itself. Other S3-compatible storages work too: Backblaze B2 (https://s3.<region>.backblazeb2.com), Yandex Object Storage (https://storage.yandexcloud.net), Wasabi, Hetzner, Selectel — paste their S3 address.",
  storage: "Storage", storageOther: "S3-compatible", region: "region",
  kindS3: "S3 storage (R2, B2…)", kindYd: "Yandex Disk",
  ydLead: "The music can live right on your Yandex Disk: 5 GB free, more with a Yandex 360 plan. Audio already on the Disk shows up in the collection straight away.",
  ydHow: "The program sees every audio file on the Disk. Uploads go into a folder named after the dropped folder (D:\\Music\\… → “Music/…” on the Disk).",
  ydSignIn: "Sign in with Yandex", ydType: "The code for Yandex:", ydPage: "Open this page in the browser where you are signed in to the right Yandex account, and type the code:", ydWaiting: "Waiting for you to type the code and allow access…",
  ydRememberSub: "The access token is stored encrypted; the program never sees your Yandex password.",
  ydConnected: (l) => `Yandex Disk ${l} is connected`, ydMusic: "Audio and pictures on the Disk", ydForget: "Sign out of Yandex",
  ydNotBuilt: "Yandex sign-in isn't set up in this build: the program needs a Yandex OAuth registration.",
  kindGd: "Google Drive",
  kindOd: "OneDrive",
  browserWaiting: "Open the link in the browser where you are signed in to the right account and allow access, then come back here.", copyCode: "Copy the code", signAgain: "Cancel sign-in", copyLink: "Copy the link", copied: "Copied ✓", openDefault: "Open in the default browser", linkWait: "Preparing the link…",
  tokenSub: "The access token is stored encrypted; the program never sees your password.",
  gd: {
    lead: "The music can live on your Google Drive: 15 GB free (shared with Gmail and Photos), more with Google One.",
    how: "The program sees only what it uploaded itself: everything goes into the “Melobox” folder on the Drive. Files you put on the Drive before are hidden from it — that's how Google allows access without reviewing the program.",
    signIn: "Sign in with Google", connected: (l) => `Google Drive ${l} is connected`, music: "Files in the Melobox folder", forget: "Sign out of Google",
    notBuilt: "Google sign-in isn't set up in this build: the program needs a Google Cloud registration.",
  },
  od: {
    lead: "The music can live in your OneDrive: 5 GB free, 100 GB and more with Microsoft 365. Audio already in OneDrive shows up in the collection straight away.",
    how: "The program sees every audio file in OneDrive. Uploads go into a folder named after the dropped folder (D:\\Music\\… → “Music/…”).",
    signIn: "Sign in with Microsoft", connected: (l) => `OneDrive (${l}) is connected`, music: "Audio and pictures in OneDrive", forget: "Sign out of Microsoft",
    notBuilt: "Microsoft sign-in isn't set up in this build: the program needs a Microsoft Entra registration.",
  },
  signDenied: "Access wasn't allowed on the sign-in page.", signExpired: "The sign-in took too long — try again.",
  ydDenied: "Access wasn't allowed on Yandex's page.", ydNoDisk: "This Yandex account has no Disk. That happens with an account made on another mail, without a Yandex login. Open disk.yandex.ru and complete the account, or sign in with another one.", ydExpired: "The code expired — sign in again.",
  tipBucket: "A bucket is the top-level “folder” in R2 the music goes into. Its name is in Cloudflare → R2 → the bucket list, and in the key list (API Tokens) in the “Applied to” column. Not the “Token name”: that's the key's own name and doesn't go here. No bucket yet? R2 → Create bucket.",
  tipKey: "The access key's ID. Cloudflare → R2 → Manage API tokens → Create API token. Shown after creating it, 32 characters. Other storages have keys of other shapes (B2: keyID; Yandex: the static key ID).",
  tipKeyWrite: "This program needs a key with “Object Read & Write” on your bucket: R2 → Manage API tokens → Create API token → Permissions: Object Read & Write.",
  tipKeyRead: "The phone needs a key with “Object Read only”: it never deletes or changes anything in the cloud.",
  tipSecret: "The secret half of the key (64 characters for R2). Cloudflare shows it only once, right after the key is created. Lost it? Create a new key.",
  tipName: "A label for the collection on the phone, to tell clouds apart. May be empty.",
  remember: "Remember on this computer",
  rememberSub: "The secret is stored encrypted by Windows (DPAPI) and can only be decrypted under your account.",
  check: "Check and save", checking: "Checking…", forget: "Forget the key",
  connected: b => `Connected: bucket “${b}”, writing allowed`,
  objects: "Files in the bucket", used: "Used", cost: "Storage per month", free: "free (up to 10 GB)",
  readOnly: "This key is read-only, so uploads won't work. In Cloudflare (R2 → Manage API tokens) create a key with “Object Read & Write” for this bucket.",
  upTitle: "Upload to the cloud",
  upLead: "Drop a music folder: it is compared with the bucket and only what's new is uploaded. The phone sees the tracks after a sync.",
  noCloud: "Connect the cloud first", noCloudSub: "Enter the bucket and a key that can write on the Storages tab.", toCloud: "Open Storages",
  drop: "Drop a music folder here", or: "or", choose: "Choose a folder",
  dropHint: "FLAC, ALAC, MP3, AAC, Ogg, Opus, WAV and folder covers (cover.jpg, folder.jpg). Other files are skipped.",
  dropFile: "Drop a folder, not files.",
  scanning: "Comparing with the cloud…",
  folder: "Folder", asKey: "Goes to the cloud as",
  sNew: "new", sChg: "changed", sOk: "already in the cloud", sAll: "files",
  fAll: "All", fNew: "New", fChg: "Changed", fOk: "In the cloud",
  start: (n, size) => `Upload ${n} · ${size}`, other: "Another folder", nothing: "Everything is in the cloud already.",
  chgNote: "“Changed” — same path, different size (retagged, say). They replace the old ones. Nothing is ever deleted from the cloud.",
  more: n => `… and ${n} more`,
  uploading: "Uploading", paused: "Paused", pause: "Pause", resume: "Resume", stop: "Stop",
  left: "left", now: "Now",
  done: "Done: everything is uploaded",
  doneSub: "The phone picks up the new tracks on its next cloud sync (Melobox → Settings → Cloud → Refresh).",
  stoppedMsg: "Upload stopped. Files already uploaded stay in the cloud.",
  failedN: n => `Failed: ${n}`, retry: "Retry",
  resumeAsk: f => `Last time the upload of ${f} didn't finish. Continue? What's already uploaded isn't sent again.`,
  resumeYes: "Continue", resumeNo: "Forget it",
  stNew: "new", stChg: "changed", stOk: "in cloud",
  min: "min", sec: "s", mbps: "MB/s",
  title: "Connect a phone",
  pqBucket: "Or an S3 bucket with a read-only key",
  pq: {
    yadisk: { title: (a) => `Yandex Disk ${a}`, how: "Yandex gives the phone separate <b>read-only</b> access. Press “Show QR”, type the code on Yandex's page and allow access — the QR appears on the right.",
      note: "The read-only token works for about a year; then make a new QR." },
    gdrive: { title: (a) => `Google Drive ${a}`, how: "Google can't give read-only access to the Melobox folder, so the phone gets this program's access. The phone app has nothing that changes or deletes anything in the cloud.",
      note: "Don't show this QR to others. You can take the access back in your Google account → “Third-party apps”." },
    onedrive: { title: (a) => `OneDrive (${a})`, how: "Microsoft gives the phone separate <b>read-only</b> access. Press “Show QR” and confirm on Microsoft's page — the QR appears on the right.",
      note: "You can take the access back in your Microsoft account → Privacy → Apps and services." },
  },
  lead: "Paste a read-only key and scan the QR code with Melobox on the phone. The keys are not sent anywhere and not saved.",
  name: "Collection name (optional)",
  make: "Show QR", clear: "Clear", empty: "The QR code appears here",
  scan: "Melobox → Settings → Cloud → Scan QR", copy: "Copy the text", copied: "Copied",
  warn: "Read-only key only: the phone never needs a key that can write.",
};
document.documentElement.lang = ru ? "ru" : "en";

const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
const nf = new Intl.NumberFormat(ru ? "ru-RU" : "en-US", { maximumFractionDigits: 1 });
const size = (b) => b >= 1e9 ? `${nf.format(b / 1e9)} ${ru ? "ГБ" : "GB"}` : b >= 1e6 ? `${nf.format(b / 1e6)} ${ru ? "МБ" : "MB"}` : `${nf.format(b / 1e3)} ${ru ? "КБ" : "KB"}`;
const count = (n) => new Intl.NumberFormat(ru ? "ru-RU" : "en-US").format(n);
const duration = (s) => s >= 90 ? `${Math.round(s / 60)} ${T.min}` : `${Math.max(1, Math.round(s))} ${T.sec}`;
// R2: 10 GB free, then $0.0185 per GB-month (Cloudflare price from 2027).
const cost = (b) => b <= 10e9 ? T.free : `≈ $${((b / 1e9 - 10) * 0.0185).toFixed(2)}`;
const ICON_FOLDER = '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M10 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z"/></svg>';

const S = {
  screen: "collection",
  // collection
  src: { musicFolder: "", clouds: 0 }, coll: null, cstep: "idle", cprog: null, cerror: "",
  loc: "all", cview: "tracks", group: null, q: "", picked: new Set(), open: null, csub: "", pl: -1, importing: false,
  sort: { coll: null, albums: null, artists: null, pl: null }, pq: "", ploc: "all", menu: -1, modal: null, toast: null,
  cols: { id: "", name: "", storages: [] }, usage: {}, add: "", edit: "", upTo: "", copiesOnly: false, rk: {}, ydReady: [],
  ro: false, cloudError: "", checking: false,
  step: "empty", // empty, resume, scanning, ready, uploading
  unfinished: "", plan: null, filter: "all", scanError: "", progress: null,
  qrText: "",
};

const $ = (id) => document.getElementById(id);
const connected = () => S.cols.storages.length > 0;
const kindName = (k) => ({ yadisk: T.kindYd, gdrive: T.kindGd, onedrive: T.kindOd })[k] || "S3";
const stById = (id) => S.cols.storages.find((x) => x.id === id);
const stName = (id) => { const x = stById(id); return x ? x.name || kindName(x.kind) : id; };
const mainId = () => (S.cols.storages[0] || {}).id || "";
// Free space of a storage, or null when its size is unknown.
function freeOf(id) {
  const u = S.usage[id], x = stById(id);
  if (!u || !u.quota) return null;
  return Math.max(0, u.quota - (x && x.kind ? u.used : u.bytes));
}
async function loadStorages() {
  S.cols = await Storages();
  S.cols.storages = S.cols.storages || [];
  if (!stById(S.upTo)) S.upTo = mainId();
}
function loadUsage() {
  for (const x of S.cols.storages) {
    Usage(x.id).then((u) => { S.usage[x.id] = u; if (S.screen === "cloud" || S.screen === "upload" || (S.modal && S.modal.kind === "upto")) render(); })
      .catch((e) => { S.usage[x.id] = { error: String(e) }; if (S.screen === "cloud") render(); });
  }
}

// A field: grey example inside, "?" next to the label explains it on hover or keyboard focus.
function input(id, label, ph, tip, secret, value) {
  return `<label for="${id}"><span class="lbl">${label}${tip ? `<span class="tip" tabindex="0" role="note" aria-label="${esc(tip)}">?<span class="bubble">${esc(tip)}</span></span>` : ""}</span>` +
    `<input id="${id}" spellcheck="false" autocomplete="off" value="${esc(value || "")}"${secret ? ' type="password"' : ""}${ph ? ` placeholder="${esc(ph)}"` : ""}></label>`;
}
const app = document.querySelector("#app");

function side() {
  const item = (k, label, extra = "") =>
    `<button class="nav" data-go="${k}" aria-current="${S.screen === k ? "page" : "false"}">${label}${extra}</button>`;
  const p = S.progress;
  const badge = S.step === "uploading" && p && p.totalBytes ? `<span class="badge">${Math.floor((p.sentBytes / p.totalBytes) * 100)}%</span>` : "";
  return `<div class="brand"><img src="${logo}" alt=""><span class="wordmark">melobox</span></div>
    ${item("collection", T.collection)}
    ${item("playlists", T.vPlaylists, S.coll && S.coll.playlists.length ? `<span class="count">${S.coll.playlists.length}</span>` : "")}
    ${item("upload", T.upload, badge)}
    ${item("cloud", T.cloud, `<span class="dot ${connected() ? "" : "off"}"></span>`)}
    ${item("phone", T.phone)}
    <div class="foot">v0.5.0</div>`;
}

// ---------- Storages ----------
// A sign-in address the user copies into the browser of their choice (or opens in the default one).
const linkBox = (url) => `<div class="linkbox"><div class="mono url">${esc(url)}</div>
  <div class="row"><button class="btn small" type="button" data-act="copy" data-text="${esc(url)}">${T.copyLink}</button>
    <button class="btn small ghost" type="button" data-act="openUrl" data-url="${esc(url)}">${T.openDefault} ↗</button></div></div>`;

// Yandex's code and the page to type it in.
const codeBox = (code) => `<div class="ydcode"><div class="hint">${T.ydType}</div>
  <div class="row"><div class="code mono">${esc(code.userCode)}</div><button class="btn small" type="button" data-act="copy" data-text="${esc(code.userCode)}">${T.copyCode}</button></div>
  <div class="hint">${T.ydPage}</div>${linkBox(code.url)}<div class="hint">${T.ydWaiting}</div></div>`;

function viewYandex() {
  if (!S.ydAvail) return `<div class="card"><p>${T.ydLead}</p><div class="status err">${T.ydNotBuilt}</div></div>`;
  const y = S.yd;
  return `<div class="card"><p>${T.ydLead}</p><p class="hint">${T.ydHow}</p>
    ${y && y.code ? `${codeBox(y.code)}
      <div class="row"><button class="btn ghost" type="button" data-act="ydCancel">${T.cancel}</button></div>`
    : `<label class="check"><input type="checkbox" id="ydRemember" checked><span>${T.remember}<small>${T.ydRememberSub}</small></span></label>
      <div class="error" role="alert">${esc((y && y.error) || "")}</div>
      <div class="row"><button class="btn" type="button" data-act="ydStart" ${y && y.starting ? "disabled" : ""}>${T.ydSignIn}</button>
        <button class="btn ghost" type="button" data-act="addBack">${T.back}</button></div>`}
  </div>`;
}

// Google Drive and OneDrive: sign-in in the browser. t: the kind's texts.
function viewBrowserCloud(kind, t) {
  if (!S.avail[kind]) return `<div class="card"><p>${t.lead}</p><div class="status err">${t.notBuilt}</div></div>`;
  const g = S.signin && S.signin.kind === kind ? S.signin : null;
  return `<div class="card"><p>${t.lead}</p><p class="hint">${t.how}</p>
    ${g && g.waiting ? `<p>${T.browserWaiting}</p>${g.url ? linkBox(g.url) : `<p class="hint">${T.linkWait}</p>`}<div class="row"><button class="btn ghost" type="button" data-act="signCancel">${T.signAgain}</button><button class="btn ghost" type="button" data-act="addBack">${T.back}</button></div>`
    : `<label class="check"><input type="checkbox" id="signRemember" checked><span>${T.remember}<small>${T.tokenSub}</small></span></label>
      <div class="error" role="alert">${esc((g && g.error) || "")}</div>
      <div class="row"><button class="btn" type="button" data-act="signIn" data-kind="${kind}">${t.signIn}</button>
        <button class="btn ghost" type="button" data-act="addBack">${T.back}</button></div>`}
  </div>`;
}

// A bucket's address and key: a new storage, or a new key for one already connected (S.edit).
function s3Form() {
  const c = S.edit ? stById(S.edit) || {} : {};
  const f = (id, label, value, ph, tip, pw) => input(id, label, ph, tip, pw, value);
  return `<p class="lead">${T.cloudLead}</p><p><a href="#" class="link" data-act="guide">${T.guide} ↗</a></p>
    <form class="card" id="cloudForm">
      ${f("address", T.address, c.endpoint, T.phAddress, T.tipAddress)}
      ${f("bucket", T.bucket, c.where, T.phBucket, T.tipBucket)}
      ${f("key", T.key, c.accessKey, T.phKey, T.tipKey + " " + T.tipKeyWrite)}
      ${f("secret", T.secret, "", c.id ? T.secretKept : T.phSecret, T.tipSecret, true)}
      ${f("stname", T.stNameLabel, c.name, T.stNamePh, "")}
      <label class="check"><input type="checkbox" id="remember" ${c.id && !c.saved ? "" : "checked"}><span>${T.remember}<small>${T.rememberSub}</small></span></label>
      <div class="error" role="alert">${esc(S.cloudError)}</div>
      ${S.ro ? `<div class="status err">${T.readOnly}</div>` : ""}
      <div class="row"><button class="btn" type="submit" ${S.checking ? "disabled" : ""}>${S.checking ? T.checking : T.check}</button>
        <button class="btn ghost" type="button" data-act="addBack">${T.back}</button></div>
    </form>`;
}

function storageCard(x) {
  const u = S.usage[x.id], free = freeOf(x.id);
  let use = `<span class="muted">…</span>`, pct = 0;
  if (u && u.error) use = `<span style="color:var(--danger);user-select:text">${esc(u.error)}</span>`;
  else if (u) {
    const used = x.kind ? u.used : u.bytes;
    pct = u.quota ? Math.min(100, (used / u.quota) * 100) : 0;
    use = `${T.stFiles(count(u.objects))} · ${size(u.bytes)}${u.quota ? ` · ${T.stUsed(size(used), size(u.quota))} · ${T.stFree(size(free))}` : ""}`;
  }
  const several = S.cols.storages.length > 1;
  const what = x.kind ? `${kindName(x.kind)} · <span class="mono">${esc(x.where)}</span>`
    : `${esc(x.provider || T.storageOther)} · <span class="mono">${esc(x.where)}</span> · ${T.region} <span class="mono">${esc(x.region)}</span>`;
  return `<div class="card">
    <div class="row spread" style="align-items:flex-start"><div><b style="font-size:16px">${esc(x.name || kindName(x.kind))}</b> ${x.main ? `<span class="tag">${T.stMain}</span>` : ""}
      <div class="hint" style="margin-top:4px">${what}</div></div>
      <div class="row" style="gap:6px">${x.main ? "" : `<button class="btn ghost small" data-stmain="${x.id}">${T.stMakeMain}</button>`}
        <button class="btn ghost small" data-strename="${x.id}">${T.stRename}</button>
        ${x.kind ? "" : `<button class="btn ghost small" data-stedit="${x.id}">${T.stEdit}</button>`}
        ${x.main && several ? "" : `<button class="btn ghost small" data-stoff="${x.id}">${T.stOff}</button>`}</div></div>
    ${u && u.quota ? `<div class="bar" style="margin:12px 0 6px"><i style="width:${pct}%;${pct > 90 ? "background:var(--danger)" : ""}"></i></div>` : ""}
    <div class="row spread mono muted" style="font-size:12px;margin-top:8px"><span>${use}</span>
      ${x.kind ? "" : `<label class="row" style="gap:6px;margin:0" title="${esc(T.stLimitTip)}">${T.stLimit}<input type="number" min="0" step="1" data-stlimit="${x.id}" value="${x.limitGB || 0}" style="width:80px"></label>`}</div>
  </div>`;
}

function viewCloud() {
  const head = `<h1>${T.cloudTitle}</h1>`;
  if (S.add === "pick") {
    const tile = (k, title, sub) => `<button class="btn ghost" style="display:flex;flex-direction:column;align-items:flex-start;gap:4px;padding:14px 16px;text-align:left" data-addkind="${k}"><b>${title}</b><span class="hint">${sub}</span></button>`;
    return head + `<div class="card"><h2>${T.stAddTitle}</h2><div style="display:grid;grid-template-columns:1fr 1fr;gap:10px">
      ${tile("s3", T.kindS3, T.stS3Sub)}${tile("yadisk", T.kindYd, T.stDriveSub)}${tile("gdrive", T.kindGd, T.stDriveSub)}${(S.avail || {}).onedrive ? tile("onedrive", T.kindOd, T.stDriveSub) : ""}</div>
      <div class="row" style="margin-top:14px"><button class="btn ghost" data-act="addBack">${T.back}</button></div></div>`;
  }
  if (S.add === "s3" || S.edit) return head + s3Form();
  if (S.add === "yadisk") return head + viewYandex();
  if (S.add === "gdrive") return head + viewBrowserCloud("gdrive", T.gd);
  if (S.add === "onedrive") return head + viewBrowserCloud("onedrive", T.od);
  const list = S.cols.storages.length ? S.cols.storages.map(storageCard).join("") : `<div class="card"><p class="muted" style="margin:0">${T.stNone}</p></div>`;
  return head + `<p class="lead">${T.stLead}</p>` + toast() + list + `<div class="row"><button class="btn" data-act="addPick">${T.stAdd}</button></div>
    ${S.cols.storages.length ? `<p class="note">${T.stFile}</p>` : ""}`;
}

// ---------- Upload ----------
const statusText = { new: T.stNew, chg: T.stChg, ok: T.stOk };
const LIMIT = 400;

function fileList() {
  const items = S.plan.items.filter((it) => S.filter === "all" || it.status === S.filter);
  const rows = items.slice(0, LIMIT).map((it) =>
    `<div class="frow"><span class="k" title="${esc(it.key)}">${esc(it.key)}</span><span class="sz">${size(it.size)}</span><span class="st ${it.status}">${statusText[it.status]}</span></div>`).join("");
  return `<div class="files">${rows}${items.length > LIMIT ? `<div class="frow"><span class="k muted">${T.more(count(items.length - LIMIT))}</span></div>` : ""}</div>`;
}

function filters() {
  return `<div class="chips">${[["all", T.fAll], ["new", T.fNew], ["chg", T.fChg], ["ok", T.fOk]].map(([k, t]) =>
    `<button class="chip" data-filter="${k}" aria-pressed="${S.filter === k}">${t}</button>`).join("")}</div>`;
}

function where() {
  return `<div class="kv where"><span>${T.upTo}</span><span class="mono">${esc(stName(S.upTo))}</span><span>${T.folder}</span><span class="mono">${esc(S.plan.root)}</span>
    ${S.plan.example ? `<span>${T.asKey}</span><span class="mono">${esc(S.plan.example)}</span>` : ""}</div>`;
}

// The storage chips: where the next upload goes, with its free space.
function targets(enabled) {
  if (S.cols.storages.length < 2) return "";
  return `<div class="row" style="margin-bottom:14px;gap:8px"><span class="muted">${T.upTo}:</span>${S.cols.storages.map((x) => {
    const f = freeOf(x.id);
    return `<button class="chip" data-upto="${x.id}" aria-pressed="${S.upTo === x.id}" ${enabled ? "" : "disabled"}>${x.main ? "★ " : ""}${esc(x.name || kindName(x.kind))}${f != null ? `<span class="n">${T.stFree(size(f))}</span>` : ""}</button>`;
  }).join("")}</div>`;
}

function viewUpload() {
  if (!connected()) {
    return `<h1>${T.upTitle}</h1><div class="card"><div class="status warn">${T.noCloud}</div><p class="muted">${T.noCloudSub}</p>
      <button class="btn" data-go="cloud">${T.toCloud}</button></div>`;
  }
  const head = `<h1>${T.upTitle}</h1><p class="lead">${T.upLead}</p>`;
  if (S.step === "resume") {
    return head + `<div class="card"><div class="status warn">${esc(T.resumeAsk(S.unfinished))}</div>
      <div class="row"><button class="btn" data-act="resumeOld">${T.resumeYes}</button><button class="btn ghost" data-act="discardOld">${T.resumeNo}</button></div></div>`;
  }
  if (S.step === "empty") {
    return head + targets(true) + `<div class="drop" data-act="choose">${ICON_FOLDER}<b>${T.drop}</b><span>${T.or}</span>
      <button class="btn" type="button">${T.choose}</button><span class="hint">${T.dropHint}</span></div>
      ${S.scanError ? `<div class="error">${esc(S.scanError)}</div>` : ""}`;
  }
  if (S.step === "scanning") {
    return head + `<div class="card"><h2>${T.scanning}</h2><div class="bar indet"><i></i></div><div class="mono muted">${esc(S.scanRoot || "")}</div></div>`;
  }
  const p = S.plan;
  if (S.step === "ready") {
    const stats = `<div class="stats"><div class="stat new"><b>${count(p.new)}</b><span>${T.sNew}</span></div>
      <div class="stat chg"><b>${count(p.changed)}</b><span>${T.sChg}</span></div>
      <div class="stat ok"><b>${count(p.inCloud)}</b><span>${T.sOk}</span></div>
      <div class="stat"><b>${count(p.items.length)}</b><span>${T.sAll} · ${size(p.allBytes)}</span></div></div>`;
    const free = freeOf(S.upTo);
    const noFit = free != null && p.upBytes > free ? `<div class="status err" style="margin:0 0 14px">${esc(T.upNoFit(stName(S.upTo), size(p.upBytes), size(free)))}</div>` : "";
    return head + targets(true) + `<div class="card">${where()}${noFit}${stats}${filters()}${fileList()}
      ${p.changed ? `<p class="note">${T.chgNote}</p>` : ""}
      <div class="row" style="margin-top:16px">${p.upFiles ? `<button class="btn" data-act="start">${T.start(count(p.upFiles), size(p.upBytes))}</button>` : `<span class="muted">${T.nothing}</span>`}
        <button class="btn ghost" data-act="other">${T.other}</button></div></div>`;
  }
  // uploading
  const g = S.progress || { state: "running", sentBytes: 0, totalBytes: p.upBytes, doneFiles: 0, totalFiles: p.upFiles, current: [], failed: [], speed: 0 };
  const pct = g.totalBytes ? Math.floor((g.sentBytes / g.totalBytes) * 100) : 0;
  const failed = g.failed || [];
  let body;
  if (g.state === "done" || g.state === "stopped") {
    body = g.state === "stopped" ? `<div class="status warn">${T.stoppedMsg}</div>`
      : failed.length ? "" : `<div class="status">✓ ${T.done}</div><p class="hint">${T.doneSub}</p>`;
    if (failed.length) {
      body += `<div class="status err">${T.failedN(failed.length)}</div>
        <div class="files">${failed.map((f) => `<div class="frow"><span class="k" title="${esc(f.key)}">${esc(f.key)}</span><span class="st err" style="grid-column:span 2" title="${esc(f.error)}">${esc(f.error)}</span></div>`).join("")}</div>
        <div class="row" style="margin-top:14px"><button class="btn" data-act="retry">${T.retry}</button><button class="btn ghost" data-act="other">${T.other}</button></div>`;
    } else {
      body += `<div class="row" style="margin-top:14px"><button class="btn ghost" data-act="other">${T.other}</button></div>`;
    }
  } else {
    const paused = g.state === "paused";
    const left = g.speed > 0 ? `${duration((g.totalBytes - g.sentBytes) / g.speed)} ${T.left}` : "";
    body = `<h2>${paused ? T.paused : T.uploading} · ${pct}%</h2><div class="bar"><i style="width:${pct}%"></i></div>
      <div class="row mono muted spread"><span>${count(g.doneFiles)} / ${count(g.totalFiles)} · ${size(g.sentBytes)} / ${size(g.totalBytes)}</span>
        <span>${paused ? "" : `${nf.format(g.speed / 1e6)} ${T.mbps}${left ? " · " + left : ""}`}</span></div>
      ${!paused && g.current && g.current.length ? `<div class="cur"><div class="muted">${T.now}</div>${g.current.map((c) => {
        const cp = c.size ? Math.floor((c.sent / c.size) * 100) : 0;
        return `<div class="curfile"><span class="mono k" title="${esc(c.key)}">${esc(c.key)}</span><span class="mono muted">${cp}%</span><div class="small-bar"><i style="width:${cp}%"></i></div></div>`;
      }).join("")}</div>` : ""}
      ${failed.length ? `<div class="status err" style="margin-top:12px">${T.failedN(failed.length)}</div>` : ""}
      <div class="row" style="margin-top:16px"><button class="btn ghost" data-act="${paused ? "resume" : "pause"}">${paused ? T.resume : T.pause}</button>
        <button class="btn ghost" data-act="stop">${T.stop}</button></div>`;
  }
  return head + `<div class="card">${body}</div><div class="card">${where()}</div>`;
}

// ---------- Collection ----------
const ROWS = 500;
const FILE_CATS = ["both", "cloud", "pc"];
const match = (t, q) => !q || `${t.title} ${t.artist} ${t.albumArtist || ""} ${t.album}`.toLowerCase().includes(q);
const files = (c) => c.tracks.filter((t) => t.state !== "none");
let shownGroups = []; // the album / artist rows on screen, for clicks
let shownTracks = []; // the tracks on screen in their order, for "playlist of what is shown"

// Sorting by a column: one click sorts, the next reverses.
const collator = new Intl.Collator(ru ? "ru" : "en", { numeric: true, sensitivity: "base" });
const STATE_ORDER = { both: 0, cloud: 1, pc: 2, none: 3 };
function sortBy(rows, sort, get) {
  if (!sort || !get[sort.key]) return rows;
  const g = get[sort.key];
  return [...rows].sort((a, b) => {
    const x = g(a), y = g(b);
    const c = typeof x === "number" ? x - y : (x === "") - (y === "") || collator.compare(x, y); // blanks last
    return c * sort.dir;
  });
}
const th = (scope, key, label) => {
  const s = S.sort[scope];
  const arrow = s && s.key === key ? (s.dir > 0 ? " ▲" : " ▼") : "";
  return `<button class="th ${arrow ? "on" : ""}" data-sort="${key}" data-scope="${scope}">${label}${arrow}</button>`;
};
const TRACK_SORT = {
  title: (t) => t.title || "", artist: (t) => t.artist || "", album: (t) => t.album || "",
  where: (t) => STATE_ORDER[t.state], n: (t) => t.n,
};

function sourcesCard() {
  const f = S.src.musicFolder;
  return `<div class="card"><h2>${T.srcTitle}</h2><p class="hint" style="margin:-4px 0 16px">${T.srcLead}</p>
    <div class="kv" style="grid-template-columns:200px 1fr;align-items:center;gap:12px 14px">
      <span>💻 ${T.srcPc}</span><span class="row"><span class="mono">${f ? esc(f) : `<span class="muted">${T.notChosen}</span>`}</span>
        <button class="btn ghost small" data-act="musicFolder">${f ? T.changeFolder : T.chooseFolder}</button></span>
      <span>☁ ${T.srcCloud}</span><span class="row">${S.src.clouds ? `<span class="mono">${S.cols.storages.map((x) => esc(x.name || kindName(x.kind))).join(" · ")}</span><span style="color:var(--ok)">✓ ${T.cloudOn}</span>`
        : `<span class="muted">${T.cloudOff}</span><button class="btn ghost small" data-go="cloud">${T.toCloud2}</button>`}</span></div>
    ${S.cerror ? `<div class="error" style="margin-top:12px">${esc(S.cerror)}</div>` : ""}
    <div class="row" style="margin-top:18px"><button class="btn" data-act="build" ${f || S.src.clouds ? "" : "disabled"}>${T.build}</button></div></div>`;
}

function buildingCard() {
  const p = S.cprog;
  const pct = p && p.total ? Math.floor((p.done / p.total) * 100) : 0;
  return `<div class="card"><h2>${T.building}</h2>
    <div class="bar ${p && p.total ? "" : "indet"}"><i style="${p && p.total ? `width:${pct}%` : ""}"></i></div>
    <div class="mono muted">${p && p.phase === "tags" && p.total ? T.reading(count(p.done), count(p.total)) : T.listing}</div>
    <p class="hint">${T.readingNote}</p></div>`;
}

const back = (label) => `<button class="back" data-act="back">← ${label}</button>`;
const toast = () => S.toast ? `<div class="toast">${S.toast.text}${S.toast.pl >= 0 ? ` <a href="#" data-plopen="${S.toast.pl}">${T.open}</a>` : ""}</div>` : "";

// The name a playlist of what is on screen gets by default.
function shownName(rows) {
  if (S.group) return S.group.kind === "album" ? S.group.album || "—" : S.group.artist || "—";
  if (S.loc === "all" && !S.q.trim()) return T.wholeColl;
  return S.q.trim() || T.cat[S.loc] || T.collection;
}

function viewCollection() {
  const head = `<h1>${T.collection}</h1><p class="lead">${T.colLead}</p>`;
  if (S.cstep === "building") return head + buildingCard();
  const c = S.coll;
  if (!c) return head + sourcesCard();

  const all = files(c);
  const n = { both: 0, cloud: 0, pc: 0 };
  for (const t of all) n[t.state]++;
  const q = S.q.trim().toLowerCase();
  const inGroup = (t) => !S.group || (S.group.kind === "album"
    ? (t.album || "") === S.group.album && (t.albumArtist || t.artist || "") === S.group.artist
    : (t.albumArtist || t.artist || "") === S.group.artist);
  const rows = sortBy(all.filter((t) => (S.loc === "all" || t.state === S.loc) && match(t, q) && inGroup(t) && (!S.copiesOnly || (t.copies && t.copies.length))), S.sort.coll, TRACK_SORT);
  shownTracks = rows;

  const src = `<div class="sources"><span class="muted">${T.sources}:</span>
    ${c.root ? `<span class="tag">💻 ${esc(c.root)} · ${T.files(count(c.pcFiles))}</span>` : ""}
    ${(c.clouds || []).map((x) => `<span class="tag">☁ ${esc(stName(x.store))} · ${T.files(count(x.files))}</span>`).join("")}
    <button class="btn ghost small" data-act="build">↻ ${T.rebuild}</button><button class="btn ghost small" data-act="sources">${T.srcEdit}…</button></div>`;
  const chip = (k, label, num) => `<button class="chip ${k === "all" ? "" : `cat c-${k}`}" data-loc="${k}" aria-pressed="${S.loc === k}">${label}<span class="n">${count(num)}</span></button>`;
  const pcRows = rows.filter((t) => t.state === "pc");
  const summary = `<div class="card" style="padding:16px 18px"><b>${T.total(count(all.length), count(n.both + n.cloud))}</b>
    <div class="chips" style="margin:12px 0 0">${chip("all", T.all, all.length)}${FILE_CATS.filter((k) => n[k]).map((k) => chip(k, T.cat[k], n[k])).join("")}</div>
    ${S.loc !== "all" ? `<p class="hint" style="margin:10px 0 0">${T.catHint[S.loc]}</p>` : ""}
    ${c.copies ? `<p class="row" style="margin:10px 0 0;color:var(--glow);font-size:13px">⚠ ${esc(T.copies(c.copies, size(c.copiesBytes)))} <a href="#" data-act="copiesOnly" style="color:inherit">${S.copiesOnly ? T.copiesAll : T.copiesShow}</a></p>` : ""}
    ${S.loc === "pc" && pcRows.length && connected() ? `<div class="row" style="margin-top:12px"><button class="btn small" data-act="upAllPc">${T.upAllPc(count(pcRows.length))}</button></div>` : ""}
    ${c.unreadable ? `<p class="hint" style="margin:10px 0 0">${T.unreadable(count(c.unreadable))}</p>` : ""}</div>`;
  const seg = `<div class="seg">${[["tracks", T.vTracks], ["albums", T.vAlbums], ["artists", T.vArtists]].map(([k, t]) =>
    `<button data-cview="${k}" aria-pressed="${S.cview === k}">${t}</button>`).join("")}</div>`;
  const tracksShown = S.group || S.cview === "tracks";
  const mk = tracksShown && rows.length ? `<button class="btn ghost small" data-act="plShown" title="${esc(T.plShownHint)}">＋ ${S.group
    ? (S.group.kind === "album" ? T.plFromAlbum : T.plFromArtist) : S.loc === "all" && !q ? T.plFromAll : T.plFromShown(count(rows.length))}</button>` : "";
  const tools = `<div class="tools">${seg}<input type="search" id="cq" placeholder="${T.find}" value="${esc(S.q)}">${S.group ? "" : mk}</div>`;

  const up = [...S.picked].filter((id) => all.some((t) => t.id === id && t.state === "pc")).length;
  const selbar = S.picked.size ? `<div class="selbar"><b>${T.sel(count(S.picked.size))}</b><span class="muted">${T.selUp(count(up))}</span><span style="flex:1"></span>
    <button class="btn ghost small" data-act="plPicked">＋ ${T.plFromPicked}</button>
    <button class="btn small" data-act="upPicked" ${up && connected() ? "" : "disabled"}>${T.upSel}</button><button class="btn ghost small" data-act="clearPick">${T.clearSel}</button></div>` : "";

  let list;
  if (S.group) {
    list = `<div class="crumb">${back(S.group.kind === "album" ? T.vAlbums : T.vArtists)}
      <div class="row spread" style="width:100%"><div><h2>${esc(S.group.kind === "album" ? S.group.album || "—" : S.group.artist || "—")}</h2>
      ${S.group.kind === "album" ? `<span class="muted">${esc(S.group.artist)}</span>` : ""}</div>${mk}</div></div>` + (rows.length ? trackRows(rows) : empty(T.nothingFound));
  } else if (!rows.length) list = empty(T.nothingFound);
  else if (S.cview === "tracks") list = trackRows(rows);
  else list = groupRows(rows);
  return head + toast() + src + summary + tools + selbar + list;
}

const empty = (text) => `<div class="trows"><div class="empty-list">${text}</div></div>`;

function statusCell(t) {
  let extra = t.state === "pc" && connected() ? ` · <a href="#" data-up="${esc(t.id)}">${T.upOne}</a>`
    : t.differs ? ` <span class="muted" title="${T.differs}">≠</span>` : "";
  if (t.unsure) extra += ` <span class="muted" title="${esc(T.unsure)}">≈</span>`;
  if (t.cloud && S.cols.storages.length > 1) {
    const names = [t.cloud, ...(t.copies || [])].map((x) => esc(stName(x.store))).join(" + ");
    extra += t.copies && t.copies.length ? ` · <span style="color:var(--glow)" title="${esc(T.copyHint)}">⚠ ${names}</span>` : ` · <span class="muted">${names}</span>`;
  }
  return `<span class="st2 c-${t.state}" title="${T.catHint[t.state]}">${T.cat[t.state]}${extra}</span>`;
}

function detail(t) {
  return `<div class="detail"><span class="k">${T.dPc}</span><span class="mono">${t.pc ? esc(t.pc.path) : T.no}</span>
    <span class="k">${T.dCloud}</span><span class="mono">${t.cloud ? [t.cloud, ...(t.copies || [])].map((x) => `${S.cols.storages.length > 1 ? esc(stName(x.store)) + ": " : ""}${esc(x.key)}`).join("<br>") : T.no}</span>
    ${t.copies && t.copies.length ? `<span></span><span style="color:var(--glow)">⚠ ${esc(T.copyHint)}</span>` : ""}
    ${t.playlists ? `<span class="k">${T.dPl}</span><span>${t.playlists.map((i) => esc(plName(S.coll.playlists[i]))).join(" · ")}</span>` : ""}
    ${t.unsure ? `<span class="k">≈ ${T.inPl}</span><span>${esc(t.wanted)}<br><span class="hint">${T.unsure}</span></span>` : ""}</div>`;
}

// A checkbox that ticks every track in ids: checked when all are picked, a dash when some are.
function pickBox(ids, attr, title) {
  const n = ids.filter((id) => S.picked.has(id)).length;
  return `<input type="checkbox" ${attr} title="${esc(title)}" aria-label="${esc(title)}" ${ids.length && n === ids.length ? "checked" : ""} ${n && n < ids.length ? "data-indet" : ""}>`;
}

function trackRows(rows) {
  const shown = rows.slice(0, ROWS);
  return `<div class="trows"><div class="trow head">${pickBox(rows.map((t) => t.id), "data-pickall", T.pickAll)}${th("coll", "title", T.hTitle)}${th("coll", "artist", T.hArtist)}${th("coll", "album", T.hAlbum)}${th("coll", "where", T.hWhere)}</div>
    ${shown.map((t) => `<div class="trow click" data-open="${esc(t.id)}"><input type="checkbox" data-pick="${esc(t.id)}" ${S.picked.has(t.id) ? "checked" : ""}>
      <span class="el" title="${esc(t.title)}">${esc(t.title)}</span><span class="el sub">${esc(t.artist || "")}</span><span class="el sub">${esc(t.album || "")}</span>${statusCell(t)}</div>
      ${S.open === t.id ? detail(t) : ""}`).join("")}
    ${rows.length > ROWS ? `<div class="empty-list">${T.more(count(rows.length - ROWS))}</div>` : ""}</div>`;
}

function groupRows(rows) {
  const albums = S.cview === "albums";
  const groups = new Map();
  for (const t of rows) {
    const artist = t.albumArtist || t.artist || "";
    const k = albums ? `${t.album || ""}\u0000${artist}` : artist;
    if (!groups.has(k)) groups.set(k, { kind: albums ? "album" : "artist", album: t.album || "", artist, tracks: [] });
    groups.get(k).tracks.push(t);
  }
  for (const g of groups.values()) { g.n = g.tracks.length; g.playable = g.tracks.filter((t) => t.state !== "pc").length; }
  const scope = albums ? "albums" : "artists";
  shownGroups = sortBy([...groups.values()], S.sort[scope], {
    name: (g) => (albums ? g.album : g.artist), artist: (g) => g.artist, n: (g) => g.n, phone: (g) => g.playable / g.n,
  });
  const allIds = shownGroups.flatMap((g) => g.tracks.map((t) => t.id));
  const headRow = `<div class="trow g pick head">${pickBox(allIds, "data-pickall", T.pickAll)}${th(scope, "name", albums ? T.hAlbum : T.hArtist)}${albums ? th(scope, "artist", T.hArtist) : th(scope, "n", T.hTracks)}<span title="${esc(T.hPhoneTip)}">${th(scope, "phone", T.hPhone)}</span></div>`;
  return `<div class="trows">${headRow}${shownGroups.slice(0, ROWS).map((g, i) => {
    return `<div class="trow g pick click" data-group="${i}">${pickBox(g.tracks.map((t) => t.id), `data-pickgroup="${i}"`, albums ? T.pickAlbum : T.pickArtist)}<span class="el">${esc((albums ? g.album : g.artist) || "—")}</span>
      <span class="el sub">${esc(albums ? g.artist : T.tracksN(g.n))}</span>
      <span class="st2 ${g.playable === g.n ? "c-both" : g.playable ? "c-part" : "c-pc"}" title="${esc(T.hPhoneTip)}">${T.haveN(g.playable, g.n)}</span></div>`;
  }).join("")}${shownGroups.length > ROWS ? `<div class="empty-list">${T.more(count(shownGroups.length - ROWS))}</div>` : ""}</div>`;
}

// ---------- Playlists ----------
const plName = (p) => (p.kind === "liked" ? T.liked : p.name);
const SOURCE = { spotify: "Spotify", melobox: "Melobox" };
const srcName = (p) => SOURCE[p.source] || esc(p.source);
const dateOf = (iso) => iso ? new Date(iso).toLocaleDateString(ru ? "ru-RU" : "en-US", { day: "numeric", month: "long", year: "numeric" }) : "";
const hours = (ms) => { const m = Math.round(ms / 60000); return m >= 60 ? T.hm(Math.floor(m / 60), m % 60) : T.mOnly(m); };

function plInfo(c, p) {
  const byId = new Map(c.tracks.map((t) => [t.id, t]));
  const k = { phone: 0, pc: 0, none: 0, unsure: 0, bytes: 0, ms: 0, tracks: [] };
  p.tracks.forEach((id, i) => {
    const t = { ...byId.get(id), n: i + 1 };
    k.tracks.push(t);
    if (t.state === "pc") k.pc++;
    else if (t.state === "none") k.none++;
    else k.phone++;
    if (t.unsure) k.unsure++;
    k.bytes += (t.cloud && t.cloud.size) || (t.pc && t.pc.size) || 0;
    k.ms += t.durationMs || 0;
  });
  return k;
}

// "Spotify · imported 16 December 2026 · 21 songs · 1 h 24 min · 312 MB"
function plMeta(p, k) {
  return [srcName(p), p.created ? (p.source === "melobox" ? T.madeOn : T.importedOn)(dateOf(p.created)) : "",
    T.songs(p.tracks.length), k.ms ? hours(k.ms) : "", k.bytes ? size(k.bytes) : ""].filter(Boolean).join(" · ");
}

function viewPlaylists() {
  const head = `<h1>${T.vPlaylists}</h1><p class="lead">${T.plLead}</p>`;
  if (S.cstep === "building") return head + buildingCard();
  const c = S.coll;
  if (!c) return head + `<div class="card"><p style="margin:0 0 14px">${T.needColl}</p><button class="btn" data-go="collection">${T.openColl}</button></div>`;
  if (S.csub === "add") return head + addPlaylists();
  if (S.csub === "spotify") return head + spotifyImport();
  if (S.pl >= 0 && c.playlists[S.pl]) return playlistPage(c, S.pl);

  const add = `<div class="row" style="margin-bottom:16px"><button class="btn" data-act="addPl">${T.addPl}</button>
    <span class="hint">${T.plMakeHint}</span></div>`;
  if (!c.playlists.length) return head + add + `<div class="card"><p class="muted" style="margin:0">${T.plEmpty}</p></div>`;
  const cards = c.playlists.map((p, i) => {
    const k = plInfo(c, p);
    const parts = [k.phone && `<span class="st2 c-cloud">${T.nPhone(count(k.phone))}</span>`,
      k.pc && `<span class="st2 c-pc">${T.nPc(count(k.pc))}</span>`,
      k.none && `<span class="st2 c-none">${T.nNone(count(k.none))}</span>`].filter(Boolean).join("");
    return `<div class="plcard" data-plopen="${i}"><span class="plname">${p.source === "melobox" ? "♫" : "🎧"} ${esc(plName(p))}</span>
      ${menuButton(i)}<span class="muted plmeta">${plMeta(p, k)}</span><span class="plparts">${parts}</span></div>`;
  }).join("");
  return head + toast() + add + `<div class="plcards">${cards}</div>` + savedNote(c);
}

// The "⋯" menu of a playlist: on its card and in its page header.
function menuButton(i) {
  const p = S.coll.playlists[i];
  const open = S.menu === i;
  const items = [
    S.pl !== i && `<button data-act="mOpen">${T.mOpen}</button>`,
    `<button data-act="mProps">${T.mProps}</button>`,
    p.source === "melobox" && `<button data-act="mRename">${T.mRename}</button>`,
    p.source === "spotify" && `<button data-act="mReimport">${T.mReimport}</button>`,
    `<button data-act="mExport">${T.mExport}</button>`,
    `<button data-act="mRemove" class="danger">${T.mRemove}</button>`,
  ].filter(Boolean).join("");
  return `<span class="menuwrap"><button class="dots" data-menu="${i}" aria-label="${T.mMore}" aria-expanded="${open}">⋯</button>
    ${open ? `<div class="menu" data-menuof="${i}">${items}</div>` : ""}</span>`;
}

function savedNote(c) {
  if (!c.playlists.length && !c.saveError) return "";
  return `<p class="note" style="max-width:900px">${c.saveError ? `<span style="color:var(--danger)">${esc(T.saveErr(c.saveError))}</span>`
    : connected() ? `<b>${T.synced}</b><br>${T.syncedSub}` : T.local}</p>`;
}

function whereIcons(t) {
  if (t.state === "none") return `<button class="btn ghost small" data-where="${esc(t.id)}" title="${T.whereHint}">🔍 ${T.findBtn}</button>`;
  const icons = (t.cloud ? `<span title="${T.inCloud}">☁</span>` : "") + (t.pc ? `<span title="${T.onPc}">💻</span>` : "");
  const up = t.state === "pc" && connected() ? ` <a href="#" data-up="${esc(t.id)}">${T.upOne}</a>` : "";
  return `<span class="icons">${icons}</span>${up}${t.unsure ? ` <span class="muted" title="${esc(T.unsure)}">≈</span>` : ""}`;
}

const PL_STATES = { phone: (t) => t.state === "both" || t.state === "cloud", pc: (t) => t.state === "pc", none: (t) => t.state === "none" };

function playlistPage(c, i) {
  const p = c.playlists[i];
  const k = plInfo(c, p);
  const lines = [`<p><b>${T.plPhone(count(k.phone), count(p.tracks.length))}</b></p>`];
  if (k.pc) lines.push(`<p class="row spread"><span class="st2 c-pc" style="display:inline-flex">${T.plPcOnly(k.pc)}</span>
    ${connected() ? `<button class="btn small" data-act="plUp">${T.plUpAll(count(k.pc))}</button>` : ""}</p>`);
  if (k.none) lines.push(`<p class="row spread"><span class="st2 c-none" style="display:inline-flex">${T.plNone(k.none)}</span>
    ${S.ploc !== "none" ? `<button class="btn ghost small" data-ploc="none">${T.showMissing}</button>` : ""}</p>`);
  if (k.unsure) lines.push(`<p class="hint">≈ ${T.plUnsure(count(k.unsure))}</p>`);

  const q = S.pq.trim().toLowerCase();
  const rows = sortBy(k.tracks.filter((t) => (S.ploc === "all" || PL_STATES[S.ploc](t)) && match(t, q)), S.sort.pl, TRACK_SORT);
  const num = { all: k.tracks.length, phone: k.phone, pc: k.pc, none: k.none };
  const chip = (key, label, cls) => num[key] || key === "all" ? `<button class="chip ${cls ? `cat ${cls}` : ""}" data-ploc="${key}" aria-pressed="${S.ploc === key}">${label}<span class="n">${count(num[key])}</span></button>` : "";
  const tools = `<div class="tools"><div class="chips" style="margin:0">${chip("all", T.all)}${chip("phone", T.stPhone, "c-cloud")}${chip("pc", T.cat.pc, "c-pc")}${chip("none", T.stNone, "c-none")}</div>
    <input type="search" id="pq" placeholder="${T.findPl}" value="${esc(S.pq)}"></div>`;
  const shown = rows.slice(0, ROWS);
  const list = rows.length ? `<p class="hint" style="margin:0 0 8px">${T.legend}</p><div class="trows">
    <div class="trow pl head">${th("pl", "n", "№")}${th("pl", "title", T.hTitle)}${th("pl", "artist", T.hArtist)}${th("pl", "album", T.hAlbum)}${th("pl", "where", T.hInColl)}</div>
    ${shown.map((t) => `<div class="trow pl click ${t.state === "none" ? "gone" : ""}" data-open="${esc(t.id)}"><span class="muted">${t.n}</span>
      <span class="el" title="${esc(t.title)}">${esc(t.title)}</span><span class="el sub">${esc(t.artist || "")}</span><span class="el sub">${esc(t.album || "")}</span>
      <span class="where2">${whereIcons(t)}</span></div>
      ${S.open === t.id && t.state !== "none" ? detail(t) : ""}`).join("")}
    ${rows.length > ROWS ? `<div class="empty-list">${T.more(count(rows.length - ROWS))}</div>` : ""}</div>` : empty(T.nothingFound);
  return `<div class="crumb">${back(T.allPl)}</div>
    <div class="plhead"><h1>${esc(plName(p))}</h1>${menuButton(i)}</div>
    <p class="lead">${plMeta(p, k)}</p>
    <div class="card plsum">${lines.join("")}</div>${tools}${list}${savedNote(c)}`;
}

function addPlaylists() {
  return `<div class="crumb">${back(T.allPl)}</div><div class="card"><h2>${T.addPlTitle}</h2><p class="hint" style="margin:-4px 0 14px">${T.addPlLead}</p>
    <div class="tiles"><button class="tile" data-act="spotify"><b>🎧 ${T.srcSpotify}</b><span>${T.srcSpotifySub}</span></button>
      <button class="tile" data-act="fromColl"><b>♫ ${T.srcColl}</b><span>${T.srcCollSub}</span></button>
      <button class="tile" disabled><b>📄 ${T.srcFile}</b><span>${T.srcFileSub}</span></button></div>
    <p class="hint" style="margin:12px 0 0">🧩 ${T.srcMore}: ${T.srcMoreSub}</p></div>`;
}

function spotifyImport() {
  return `<div class="crumb">${back(T.addPlTitle)}</div><div class="card"><h2>${T.spTitle}</h2><ol class="steps">${T.spSteps.map((x) => `<li>${x}</li>`).join("")}</ol>
    ${S.importing ? `<div class="bar indet" style="margin-top:16px"><i></i></div><div class="muted">${T.importing}</div>`
      : `<div class="drop" data-act="spChoose" style="margin-top:16px;padding:26px">${ICON_FOLDER}<b>${T.spDrop}</b>
      <button class="btn" type="button">${T.spChoose}</button><span class="hint">my_spotify_data.zip · Playlist1.json</span></div>`}
    ${S.cerror ? `<div class="error" style="margin-top:12px">${esc(S.cerror)}</div>` : ""}
    <p class="note">${T.spNote}</p></div>`;
}

// ---------- Dialogs: a playlist name, a playlist's properties ----------
function modal() {
  const m = S.modal;
  if (!m) return "";
  if (m.kind === "name") {
    return `<div class="modal" data-act="mClose"><form class="card" id="nameForm"><h2>${m.title}</h2>
      ${m.note ? `<p class="hint" style="margin:-4px 0 12px">${m.note}</p>` : ""}
      <label>${T.plNameLabel}<input id="plName" value="${esc(m.value)}" maxlength="120"></label>
      ${m.error ? `<div class="error">${esc(m.error)}</div>` : ""}
      <div class="row"><button class="btn" type="submit">${m.ok}</button><button class="btn ghost" type="button" data-act="mClose">${T.cancel}</button></div></form></div>`;
  }
  if (m.kind === "upto") {
    const opts = S.cols.storages.map((x) => {
      const f = freeOf(x.id), u = S.usage[x.id];
      const room = f != null ? T.stFree(size(f)) : u && !u.error ? T.upToUnknown : "…";
      const noFit = f != null && m.bytes > f;
      return `<button class="upto ${noFit ? "nofit" : ""}" data-act="upToPick" data-store="${x.id}">
        <span><b>${x.main ? "★ " : ""}${esc(x.name || kindName(x.kind))}</b><span class="hint">${x.kind ? kindName(x.kind) : esc(x.provider || T.storageOther)} · ${esc(x.where)}</span></span>
        <span class="room">${room}${noFit ? `<br><span class="bad">${T.upToNoFit}</span>` : ""}</span></button>`;
    }).join("");
    return `<div class="modal" data-act="mClose"><div class="card"><h2>${T.upToTitle(count(m.ids.length), size(m.bytes))}</h2>
      <div class="uptolist">${opts}</div>
      <div class="row" style="margin-top:14px"><button class="btn ghost" data-act="mClose">${T.cancel}</button></div></div></div>`;
  }
  if (m.kind === "confirm") {
    return `<div class="modal" data-act="mClose"><div class="card"><h2>${m.title}</h2><p class="hint" style="margin:-4px 0 14px">${m.note}</p>
      <div class="row"><button class="btn" data-act="mConfirm">${m.ok}</button><button class="btn ghost" data-act="mClose">${T.cancel}</button></div></div></div>`;
  }
  const c = S.coll, p = c.playlists[m.pl], k = plInfo(c, p);
  const row = (a, b) => b !== "" && b != null ? `<span>${a}</span><span>${b}</span>` : "";
  return `<div class="modal" data-act="mClose"><div class="card"><h2>${esc(plName(p))}</h2>
    <div class="kv" style="grid-template-columns:200px 1fr">
      ${row(T.pSource, srcName(p))}${row(p.source === "melobox" ? T.pMade : T.pImported, dateOf(p.created))}
      ${row(T.pSongs, count(p.tracks.length))}${row(T.pLength, k.ms ? hours(k.ms) : "")}${row(T.pSize, k.bytes ? size(k.bytes) : "")}
      ${row(T.stPhone, count(k.phone))}${row(T.cat.pc, count(k.pc))}${row(T.stNone, count(k.none))}${k.unsure ? row("≈", count(k.unsure)) : ""}
      ${row(T.pCloud, connected() ? `${esc(stName(mainId()))}: <span class="mono">Melobox/collection.json</span>` : T.local)}</div>
    <div class="row" style="margin-top:16px"><button class="btn ghost" data-act="mClose">${T.close}</button></div></div></div>`;
}

function askName(title, value, ok, note, then) {
  S.modal = { kind: "name", title, value, ok, note, then, error: "" };
  S.menu = -1;
  render();
  const el = $("plName");
  el.focus();
  el.select();
}

// goBack is the "←" link and Esc: one level up.
function goBack() {
  if (S.modal) { S.modal = null; render(); return; }
  if (S.menu >= 0) { S.menu = -1; render(); return; }
  if (S.screen === "playlists") {
    if (S.csub === "spotify") S.csub = "add";
    else if (S.csub) S.csub = "";
    else if (S.pl >= 0) S.pl = -1;
    else return;
  } else if (S.screen === "collection" && S.group) S.group = null;
  else return;
  S.open = null; S.cerror = "";
  render();
  document.querySelector("main").scrollTop = 0;
}

function openPlaylist(i) {
  S.screen = "playlists"; S.csub = ""; S.pl = i; S.menu = -1; S.open = null;
  S.pq = ""; S.ploc = "all"; S.sort.pl = null; S.toast = null;
  render();
  document.querySelector("main").scrollTop = 0;
}

function say(text, pl = -1) {
  S.toast = { text, pl };
  clearTimeout(say.t);
  say.t = setTimeout(() => { S.toast = null; render(); }, 8000);
}

async function importSpotify(path) {
  S.importing = true; S.cerror = ""; render();
  try {
    S.coll = normColl(await ImportSpotify(path || ""));
    S.importing = false;
    S.csub = ""; S.pl = -1;
  } catch (err) {
    S.importing = false;
    S.cerror = String(err) === "no playlists found" ? T.noPlaylists : String(err);
  }
  render();
}

// Go may send null for an empty list; the screen expects arrays.
const normColl = (c) => c && { ...c, tracks: c.tracks || [], playlists: c.playlists || [] };

async function buildCollection() {
  S.cstep = "building"; S.cprog = null; S.cerror = ""; S.open = null;
  render();
  try {
    S.coll = normColl(await BuildCollection());
    const ids = new Set(S.coll.tracks.map((t) => t.id));
    S.picked = new Set([...S.picked].filter((id) => ids.has(id)));
  } catch (err) {
    S.coll = null;
    S.cerror = String(err) === "no sources" ? T.noSources : String(err);
  }
  S.cstep = "idle";
  render();
}

// Uploads from the collection and the playlists: with several storages, ask where first.
function uploadTracks(ids) {
  if (!ids.length) return;
  if (S.cols.storages.length < 2) { startUpload(ids, mainId()); return; }
  const byId = new Map(S.coll.tracks.map((t) => [t.id, t]));
  const bytes = ids.reduce((n, id) => n + ((((byId.get(id) || {}).pc) || {}).size || 0), 0);
  S.modal = { kind: "upto", ids, bytes };
  S.menu = -1;
  loadUsage();
  render();
}

async function startUpload(ids, store) {
  S.upTo = store;
  try {
    S.plan = await UploadTracks(ids, store);
    S.picked.clear();
    S.screen = "upload"; S.step = "uploading"; S.progress = null; S.uploadedFromCollection = true;
  } catch (err) {
    S.cerror = String(err);
  }
  render();
}

// ---------- Phone QR: the whole collection ----------
function phoneStorage(x) {
  const name = `<b>${esc(x.name || kindName(x.kind))}</b> ${x.main ? `<span class="tag">★</span>` : ""} <span class="hint">${x.kind ? kindName(x.kind) : esc(x.provider || T.storageOther)} · <span class="mono">${esc(x.where)}</span></span>`;
  let body;
  if (!x.kind && x.phoneKey && !(S.rk[x.id] || {}).edit) {
    body = `<p style="color:var(--ok);margin:8px 0 0">${T.pqKeySaved} <a href="#" class="link" data-act="pqKeyEdit" data-id="${x.id}">${T.pqKeyReplace}</a></p>`;
  } else if (!x.kind) {
    const k = S.rk[x.id] || {};
    body = `<div class="hint" style="margin:8px 0 4px">${T.pqRo}</div><div class="rkrow">
      <input data-rk="${x.id}" data-f="accessKey" placeholder="${T.key}" spellcheck="false" autocomplete="off" value="${esc(k.accessKey || "")}">
      <input data-rk="${x.id}" data-f="secretKey" type="password" placeholder="${T.secret}" autocomplete="off" value="${esc(k.secretKey || "")}"></div>`;
  } else if (x.kind === "yadisk") {
    const p = S.pqyd && S.pqyd.id === x.id ? S.pqyd : null;
    body = S.ydReady.includes(x.id) ? `<p style="color:var(--ok);margin:8px 0 0">${T.pqYdOk}</p>`
      : p && p.code ? `${codeBox(p.code)}
          <button class="btn ghost small" data-act="pqCancel">${T.cancel}</button>`
      : `<p class="hint" style="margin:8px 0">${T.pqYdHow}</p><button class="btn ghost small" data-pqyd="${x.id}">${T.pqYdBtn}</button>
          ${p && p.error ? `<div class="error">${esc(p.error)}</div>` : ""}`;
  } else if (x.kind === "gdrive") {
    body = `<p class="hint" style="margin:8px 0 0">${T.pq.gdrive.how}</p>`;
  } else {
    body = `<p class="hint" style="margin:8px 0">${T.pqOd}</p><button class="btn ghost small" data-pqod="${x.id}">${T.pqOdBtn}</button>`;
  }
  return `<div class="card" style="padding:16px 18px;margin-bottom:10px">${name}${body}</div>`;
}

function viewPhone() {
  const head = `<h1>${T.title}</h1><p class="lead">${T.pqLead}</p>`;
  if (!connected()) return head + `<div class="card"><p>${T.pqNone}</p><button class="btn" data-go="cloud">${T.toCloud}</button></div>`;
  const p = S.pqr || {};
  const qr = p.invite ? `<div class="frame"><img src="${p.invite.qr}" alt="QR"></div><div class="hint">${T.scan}</div>
      ${p.invite.text.length > 1200 ? `<div class="hint" style="color:var(--glow)">${T.pqDense}</div>` : ""}
      <button class="btn ghost" type="button" data-act="pqCopy">${p.copied ? T.copied : T.copy}</button>`
    : p.waiting ? `<div class="empty">${T.browserWaiting}</div>` : `<div class="empty">${T.empty}</div>`;
  return head + `<div class="grid"><div>
      <div class="card">${input("pqname", T.pqName, T.pqNamePh, T.pqNameTip, false, S.pqName != null ? S.pqName : S.cols.name)}</div>
      ${S.cols.storages.map(phoneStorage).join("")}
      <div class="error" role="alert">${esc(p.error || "")}</div>
      <div class="row"><button class="btn" data-act="pqMake">${T.make}</button></div>
      <p class="note">${T.pqKeep}</p></div>
    <div class="qr">${qr}</div></div>`;
}

// ---------- Rendering and events ----------
// Where the list is scrolled to: kept while the same list is on screen (ticking a box must not
// jump to the top), reset when another screen, view or group opens.
let lastView = "", lastScroll = 0;
const viewKey = () => [S.screen, S.cview, S.loc, S.copiesOnly, S.group && `${S.group.kind}:${S.group.album}:${S.group.artist}`, S.pl, S.csub, S.add, S.edit].join("|");

function render() {
  const old = document.querySelector("main");
  if (old) lastScroll = old.scrollTop;
  const key = viewKey();
  app.innerHTML = `<aside class="side">${side()}</aside><main>${({ collection: viewCollection, playlists: viewPlaylists, upload: viewUpload, cloud: viewCloud, phone: viewPhone })[S.screen]()}</main>${modal()}`;
  app.querySelectorAll("[data-indet]").forEach((el) => { el.indeterminate = true; });
  const main = document.querySelector("main");
  main.scrollTop = key === lastView ? lastScroll : 0;
  lastView = key;
  toTop.hidden = main.scrollTop < 600;
}

// "Back to top": shows up once a long list is scrolled down.
const toTop = document.createElement("button");
toTop.className = "totop";
toTop.hidden = true;
toTop.textContent = "↑";
toTop.title = T.toTop;
toTop.setAttribute("aria-label", T.toTop);
toTop.addEventListener("click", () => document.querySelector("main").scrollTo({ top: 0, behavior: "smooth" }));
document.body.appendChild(toTop);
document.addEventListener("scroll", (e) => {
  if (e.target instanceof HTMLElement && e.target.tagName === "MAIN") toTop.hidden = e.target.scrollTop < 600;
}, true);
// Progress updates only the upload screen; typing elsewhere isn't disturbed.
function renderProgress() {
  if (S.screen === "upload") render();
  else document.querySelector(".side").innerHTML = side();
}

async function scan(folder) {
  if (!folder) return;
  S.screen = "upload"; S.step = "scanning"; S.scanRoot = folder; S.scanError = ""; S.filter = "all";
  render();
  try {
    S.plan = await Scan(folder, S.upTo || mainId());
    S.step = "ready";
  } catch (err) {
    S.step = "empty"; S.scanError = String(err);
  }
  render();
}

app.addEventListener("click", async (e) => {
  const go = e.target.closest("[data-go]"), act = e.target.closest("[data-act]"), flt = e.target.closest("[data-filter]");
  if (go) {
    if (go.dataset.go === S.screen) { S.group = null; S.pl = -1; S.csub = ""; } // the menu item again: back to its top
    S.screen = go.dataset.go; S.open = null; S.menu = -1; render();
    if ((S.screen === "collection" || S.screen === "playlists") && !S.coll && S.cstep !== "building" && (S.src.musicFolder || S.src.clouds)) buildCollection();
    if (S.screen === "cloud" || S.screen === "upload") loadUsage();
    return;
  }
  if (flt) { S.filter = flt.dataset.filter; render(); return; }
  // An open "⋯" menu closes on any click outside it.
  const menuBtn = e.target.closest("[data-menu]");
  if (S.menu >= 0 && !e.target.closest(".menuwrap")) { S.menu = -1; render(); if (!act) return; }
  if (menuBtn) { e.stopPropagation(); S.menu = S.menu === +menuBtn.dataset.menu ? -1 : +menuBtn.dataset.menu; render(); return; }
  const srt = e.target.closest("[data-sort]"), plc = e.target.closest("[data-ploc]");
  if (srt) {
    const sc = srt.dataset.scope, k = srt.dataset.sort, cur = S.sort[sc];
    S.sort[sc] = cur && cur.key === k ? { key: k, dir: -cur.dir } : { key: k, dir: 1 };
    render();
    return;
  }
  if (plc) { S.ploc = plc.dataset.ploc; S.open = null; render(); return; }
  const loc = e.target.closest("[data-loc]"), cv = e.target.closest("[data-cview]"), pk = e.target.closest("[data-pick]");
  const upId = e.target.closest("[data-up]"), op = e.target.closest("[data-open]"), grp = e.target.closest("[data-group]");
  // A new filter or view starts a new selection: what is ticked is always what is on screen.
  if (loc) { S.loc = loc.dataset.loc; S.picked.clear(); S.open = null; render(); return; }
  if (cv) { S.cview = cv.dataset.cview; S.group = null; S.picked.clear(); S.open = null; render(); return; }
  const pall = e.target.closest("[data-pickall]"), pgrp = e.target.closest("[data-pickgroup]");
  if (pall || pgrp) {
    const ids = pgrp ? shownGroups[+pgrp.dataset.pickgroup].tracks.map((t) => t.id)
      : S.group || S.cview === "tracks" ? shownTracks.map((t) => t.id) : shownGroups.flatMap((g) => g.tracks.map((t) => t.id));
    const all = ids.every((id) => S.picked.has(id));
    for (const id of ids) all ? S.picked.delete(id) : S.picked.add(id);
    render();
    return;
  }
  if (grp) { S.group = shownGroups[+grp.dataset.group]; S.picked.clear(); S.open = null; render(); document.querySelector("main").scrollTop = 0; return; }
  if (pk) { const id = pk.dataset.pick; S.picked.has(id) ? S.picked.delete(id) : S.picked.add(id); render(); return; }
  if (upId) { e.preventDefault(); uploadTracks([upId.dataset.up]); return; }
  const wh = e.target.closest("[data-where]"), pop = e.target.closest("[data-plopen]");
  if (wh) {
    e.preventDefault();
    const t = S.coll.tracks.find((x) => x.id === wh.dataset.where);
    if (t) BrowserOpenURL("https://bandcamp.com/search?item_type=t&q=" + encodeURIComponent(`${t.artist} ${t.title}`.trim()));
    return;
  }
  if (pop && !act) { e.preventDefault(); openPlaylist(+pop.dataset.plopen); return; }
  if (op && !act) { S.open = S.open === op.dataset.open ? null : op.dataset.open; render(); return; }
  const stm = e.target.closest("[data-stmain]"), stoff = e.target.closest("[data-stoff]"), sted = e.target.closest("[data-stedit]"), stren = e.target.closest("[data-strename]");
  const adk = e.target.closest("[data-addkind]"), upto = e.target.closest("[data-upto]"), pqyd = e.target.closest("[data-pqyd]"), pqod = e.target.closest("[data-pqod]");
  if (adk) { S.add = adk.dataset.addkind; render(); return; }
  if (sted) { S.edit = sted.dataset.stedit; S.add = ""; S.cloudError = ""; S.ro = false; render(); return; }
  if (stren) {
    const id = stren.dataset.strename;
    askName(T.stRenameTitle, stName(id), T.rename, "", async (value) => { await RenameStorage(id, value); await loadStorages(); });
    return;
  }
  if (stm) {
    const id = stm.dataset.stmain;
    S.modal = { kind: "confirm", title: esc(T.stMoveTitle(stName(id))), note: esc(T.stMoveNote(stName(mainId()), stName(id))), ok: T.stMakeMain, then: async () => {
      try { await SetMain(id); S.upTo = id; await storagesChanged(); } catch (err) { say(esc(String(err))); }
    } };
    render();
    return;
  }
  if (stoff) {
    const id = stoff.dataset.stoff;
    S.modal = { kind: "confirm", title: esc(T.stOffTitle(stName(id))), note: T.stOffNote, ok: T.stOff, then: async () => {
      try { await Disconnect(id); delete S.usage[id]; await storagesChanged(); } catch (err) { say(esc(String(err) === "main" ? T.stMainOff : String(err))); }
    } };
    render();
    return;
  }
  if (upto && !upto.disabled) {
    S.upTo = upto.dataset.upto;
    if (S.screen === "upload" && S.step === "ready" && S.plan) scan(S.plan.root); else render();
    return;
  }
  if (pqyd) {
    const id = pqyd.dataset.pqyd;
    S.pqyd = { id, starting: true }; render();
    try {
      S.pqyd = { id, code: await StartYandexPhone(id) }; render();
      await WaitYandexPhone(id);
      S.ydReady = await YandexPhoneReady();
      S.pqyd = null;
    } catch (err) {
      const m = String(err);
      S.pqyd = /canceled/.test(m) ? null : { id, error: /denied/.test(m) ? T.ydDenied : /expired/.test(m) ? T.ydExpired : m };
    }
    render();
    return;
  }
  if (pqod) {
    const id = pqod.dataset.pqod, name = $("pqname").value.trim();
    S.pqName = name; S.pqr = { waiting: true }; render();
    try { S.pqr = { invite: await PhoneQRMicrosoft(id, name) }; }
    catch (err) { const m = String(err); S.pqr = /canceled/.test(m) ? null : { error: m === "denied" ? T.signDenied : m === "expired" ? T.signExpired : m }; }
    render();
    return;
  }
  if (!act) return;
  switch (act.dataset.act) {
    case "guide": e.preventDefault(); BrowserOpenURL(T.guideUrl); break;
    case "musicFolder": {
      const dir = await ChooseMusicFolder();
      if (dir) { S.src.musicFolder = dir; S.coll = null; S.cerror = ""; render(); }
      break;
    }
    case "build": buildCollection(); break;
    case "addPl": S.screen = "playlists"; S.csub = "add"; S.cerror = ""; render(); break;
    case "spotify": S.csub = "spotify"; S.cerror = ""; render(); break;
    case "back": goBack(); break;
    case "mClose": if (act.classList.contains("modal") && e.target !== act) break; S.modal = null; render(); break;
    case "plShown": case "plPicked": {
      const ids = act.dataset.act === "plPicked" ? shownTracks.filter((t) => S.picked.has(t.id)).map((t) => t.id)
        .concat([...S.picked].filter((id) => !shownTracks.some((t) => t.id === id))) : shownTracks.map((t) => t.id);
      const name = act.dataset.act === "plPicked" ? T.newPl : shownName(shownTracks);
      askName(T.newPl, name, T.create, T.newPlNote(count(ids.length)), async (value) => {
        S.coll = normColl(await CreatePlaylist(value, ids));
        S.picked.clear();
        say(esc(T.createdMsg(value)), S.coll.playlists.length - 1);
      });
      break;
    }
    case "fromColl": S.screen = "collection"; S.csub = ""; say(T.fromCollMsg); render(); break;
    case "mOpen": openPlaylist(S.menu); break;
    case "mExport": {
      const p = S.coll.playlists[S.menu];
      S.menu = -1;
      render();
      try {
        const x = await ExportM3U8(p.id);
        if (x.path) say(esc(T.exported(x.path, x.found, x.total)));
      } catch (err) {
        say(esc(String(err)));
      }
      render();
      break;
    }
    case "mProps": S.modal = { kind: "props", pl: S.menu }; S.menu = -1; render(); break;
    case "mRename": {
      const i = S.menu, p = S.coll.playlists[i];
      askName(T.rename, p.name, T.rename, "", async (value) => { S.coll = normColl(await RenamePlaylist(p.id, value)); });
      break;
    }
    case "mReimport": S.menu = -1; S.screen = "playlists"; S.pl = -1; S.csub = "spotify"; S.cerror = ""; render(); break;
    case "mRemove": {
      const p = S.coll.playlists[S.menu];
      S.modal = { kind: "confirm", title: esc(T.rmTitle(plName(p))), note: T.rmNote, ok: T.rmOk, then: async () => {
        S.coll = normColl(await RemovePlaylist(p.id));
        S.pl = -1; S.open = null;
        say(esc(T.removedMsg(plName(p))));
      } };
      S.menu = -1;
      render();
      break;
    }
    case "mConfirm": { const m = S.modal; S.modal = null; await m.then(); render(); break; }
    case "spChoose": if (!S.importing) importSpotify(""); break;
    case "spPrivacy": e.preventDefault(); BrowserOpenURL("https://www.spotify.com/account/privacy/"); break;
    case "plUp": {
      const p = S.coll.playlists[S.pl];
      const ids = new Set(p.tracks);
      uploadTracks(S.coll.tracks.filter((t) => ids.has(t.id) && t.state === "pc").map((t) => t.id));
      break;
    }
    case "upAllPc": {
      const q = S.q.trim().toLowerCase();
      uploadTracks(S.coll.tracks.filter((t) => t.state === "pc" && match(t, q)).map((t) => t.id));
      break;
    }
    case "sources": S.coll = null; render(); break;
    case "clearPick": S.picked.clear(); render(); break;
    case "upToPick": { const ids = S.modal.ids; S.modal = null; startUpload(ids, act.dataset.store); break; }
    case "upPicked": uploadTracks([...S.picked].filter((id) => S.coll.tracks.some((t) => t.id === id && t.state === "pc"))); break;
    case "choose": scan(await ChooseFolder()); break;
    case "other": S.step = "empty"; S.plan = null; S.progress = null; render(); break;
    case "start":
      S.step = "uploading"; S.progress = null; render();
      try { await Start(); } catch (err) { S.step = "ready"; S.scanError = String(err); render(); }
      break;
    case "pause": await Pause(); break;
    case "resume": await Resume(); break;
    case "stop": await Stop(); break;
    case "retry": await RetryFailed(); break;
    case "resumeOld": {
      const folder = S.unfinished; S.unfinished = "";
      await scan(folder);
      if (S.step === "ready" && S.plan.upFiles) { S.step = "uploading"; render(); await Start(); }
      break;
    }
    case "discardOld": await DiscardUnfinished(); S.unfinished = ""; S.step = "empty"; render(); break;
    case "openUrl": e.preventDefault(); BrowserOpenURL(act.dataset.url); break;
    case "copy": {
      e.preventDefault();
      await ClipboardSetText(act.dataset.text);
      const was = act.textContent;
      act.textContent = T.copied;
      setTimeout(() => { act.textContent = was; }, 1500);
      break;
    }
    case "pqCopy": await navigator.clipboard.writeText(S.pqr.invite.text); S.pqr.copied = true; render(); break;
    case "pqCancel": await CancelYandex(); await CancelSignIn(); S.pqyd = null; if (S.pqr && S.pqr.waiting) S.pqr = null; render(); break;
    case "pqKeyEdit": e.preventDefault(); S.rk[act.dataset.id] = { edit: true }; render(); break;
    case "pqMake": {
      const name = $("pqname").value.trim();
      S.pqName = name;
      const keys = S.cols.storages.filter((x) => !x.kind).map((x) => ({ id: x.id, accessKey: (S.rk[x.id] || {}).accessKey || "", secretKey: (S.rk[x.id] || {}).secretKey || "" }));
      S.pqr = { waiting: true }; render();
      try {
        S.pqr = { invite: await PhoneQR(name, keys) };
        S.rk = {}; // remembered now: the cards show "saved" instead of the fields
        await loadStorages();
      } catch (err) {
        const m = String(err);
        S.pqr = { error: m.startsWith("yandex:") ? T.pqNeedYd : m };
      }
      render();
      break;
    }
    case "addPick": S.add = "pick"; S.edit = ""; S.cloudError = ""; S.ro = false; render(); break;
    case "addBack": await CancelYandex(); await CancelSignIn(); S.add = ""; S.edit = ""; S.yd = null; S.signin = null; S.cloudError = ""; S.ro = false; render(); break;
    case "copiesOnly": e.preventDefault(); S.copiesOnly = !S.copiesOnly; render(); break;
    case "signCancel": await CancelSignIn(); S.signin = null; render(); break;
    case "signIn": {
      const kind = act.dataset.kind, remember = $("signRemember").checked;
      S.signin = { kind, waiting: true }; render();
      try {
        await (kind === "gdrive" ? SignInGoogle : SignInMicrosoft)(remember);
        S.signin = null; S.add = ""; await storagesChanged();
      } catch (err) {
        const m = String(err);
        S.signin = /canceled/.test(m) ? null : { kind, error: m === "denied" ? T.signDenied : m === "expired" ? T.signExpired : m };
      }
      render();
      break;
    }
    case "ydCancel": await CancelYandex(); S.yd = null; render(); break;
    case "ydStart": {
      const remember = $("ydRemember").checked;
      S.yd = { starting: true }; render();
      try {
        S.yd = { code: await StartYandex() }; render();
        await WaitYandex(remember);
        S.yd = null; S.add = ""; await storagesChanged();
      } catch (err) {
        const m = String(err);
        if (/canceled/.test(m)) { S.yd = null; }
        else S.yd = { error: m === "nodisk" ? T.ydNoDisk : /denied/.test(m) ? T.ydDenied : /expired/.test(m) ? T.ydExpired : m };
      }
      render();
      break;
    }
  }
});

document.addEventListener("keydown", (e) => {
  if (e.key === "Escape" && (S.modal || !(e.target instanceof HTMLInputElement && e.target.value))) goBack();
});

app.addEventListener("change", async (e) => {
  const lim = e.target.dataset && e.target.dataset.stlimit;
  if (!lim) return;
  try { await SetLimit(lim, Math.max(0, Number(e.target.value) || 0)); await loadStorages(); loadUsage(); } catch (err) { say(esc(String(err))); render(); }
});

app.addEventListener("input", (e) => {
  if (e.target.id === "plName" && S.modal) { S.modal.value = e.target.value; return; } // survives a re-render
  if (e.target.dataset && e.target.dataset.rk) { const r = (S.rk[e.target.dataset.rk] ||= {}); r[e.target.dataset.f] = e.target.value; return; }
  if (e.target.id === "pqname") { S.pqName = e.target.value; return; }
  if (e.target.id !== "cq" && e.target.id !== "pq") return;
  const id = e.target.id;
  if (id === "cq") { S.q = e.target.value; S.picked.clear(); } else S.pq = e.target.value;
  const pos = e.target.selectionStart;
  render();
  const el = $(id);
  el.focus();
  el.setSelectionRange(pos, pos);
});

app.addEventListener("submit", async (e) => {
  if (e.target.id === "nameForm") {
    e.preventDefault();
    const m = S.modal, value = $("plName").value.trim();
    if (!value) { m.error = T.noName; m.value = value; render(); $("plName").focus(); return; }
    try {
      await m.then(value);
      S.modal = null;
    } catch (err) {
      m.error = String(err); m.value = value;
    }
    render();
    return;
  }
  e.preventDefault();
  if (e.target.id === "cloudForm") {
    S.cloudError = ""; S.ro = false; S.checking = true;
    const v = (id) => $(id).value.trim();
    const form = { address: v("address"), bucket: v("bucket"), key: v("key"), secret: v("secret"), name: v("stname"), remember: $("remember").checked };
    render();
    try {
      await Connect(S.edit || "", form.address, form.bucket, form.key, form.secret, form.name, form.remember);
      S.add = ""; S.edit = "";
      await storagesChanged();
    } catch (err) {
      if (String(err) === "readonly") S.ro = true; else S.cloudError = String(err);
    }
    S.checking = false;
    render();
  }
});

// After a storage is added, changed or removed: the list, its sizes, the collection.
async function storagesChanged() {
  await loadStorages();
  loadUsage();
  S.src = await Sources(); S.coll = null;
}

EventsOn("drop", ({ path, dir }) => {
  if (S.screen === "playlists" && S.csub === "spotify") { if (!S.importing) importSpotify(path); return; }
  if (S.step === "uploading" && S.progress && (S.progress.state === "running" || S.progress.state === "paused")) return;
  if (!dir) { S.screen = "upload"; S.step = "empty"; S.scanError = T.dropFile; render(); return; }
  if (!connected()) { S.screen = "upload"; render(); return; }
  scan(path);
});
EventsOn("progress", (p) => {
  S.progress = p;
  // After an upload the collection is outdated; the next visit rebuilds it (tags are cached).
  if ((p.state === "done" || p.state === "stopped") && S.coll) { S.coll = null; ForgetCollection(); }
  renderProgress();
});
EventsOn("signin-url", (u) => { if (S.signin && S.signin.waiting) { S.signin.url = u; render(); } });
EventsOn("collection", (p) => { S.cprog = p; if (S.screen === "collection" || S.screen === "playlists") render(); });

(async () => {
  await loadStorages();
  S.src = await Sources();
  S.ydAvail = await YandexAvailable();
  S.avail = { gdrive: await GoogleAvailable(), onedrive: await MicrosoftAvailable() };
  if (!connected() && !S.src.musicFolder) S.screen = "cloud";
  if (connected()) {
    const left = await Unfinished();
    if (left.root) { S.unfinished = left.root; S.upTo = left.store || S.upTo; S.step = "resume"; }
    loadUsage();
  }
  const p = await Progress();
  if (p && p.state) { S.progress = p; }
  if (S.step === "resume") S.screen = "upload";
  render();
  if (S.screen === "collection" && (S.src.musicFolder || S.src.clouds)) buildCollection();
})();
