// Melobox for Windows. The window speaks English, Russian when Windows is in Russian.
import "./style.css";
import logo from "../../../site/assets/logo.svg";
import {
  Storages, Usage, Connect, Disconnect, SetMain, RenameStorage, SetLimit, PhoneQR, YandexPhoneReady, Unfinished, DiscardUnfinished, ChooseFolder, Scan,
  Start, Progress, Pause, Resume, Stop, RetryFailed,
  Sources, ChooseMusicFolder, BuildCollection, UploadTracks, ForgetCollection, ImportSpotify, RemovePlaylist, CreatePlaylist, RenamePlaylist, ExportM3U8, ExportCSV, ChooseImportFile, PreviewImport, AddImport, Decide, Undecide,
  Plugins, SetPluginOn, SetPluginDev, RemovePlugin, OpenPluginsFolder, ChoosePluginPackage, InspectPlugin, InstallPlugin, LinkPluginFolder, ChoosePluginFile, RunPlugin, StopPlugin, Version, CancelScan, CopyOthers,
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
  plUnsure: (n) => `Под вопросом: ${n}. Название совпало без слов версии (Remastered, Live…).`,
  chkStrip: (n) => `≈ Под вопросом: ${n} — ${plural(n, ["песня нашлась", "песни нашлись", "песен нашлись"])} не точно (Remastered, Live…).`, chkGo: "Проверить",
  chkTitle: "Под вопросом", chkLead: "Песня из плейлиста и файл похожи, но не совпали точно — обычно это другая версия (Remastered, Live, Radio Edit). Решите один раз: программа запомнит ответ и при следующем импорте не спросит.",
  chkOf: (i, n) => `${i} из ${n}`, chkInPl: "В плейлисте", chkInColl: "Файл в коллекции", chkLists: "Плейлисты",
  chkSameLen: "длина та же", chkLen: (s) => `длина ${s > 0 ? "+" : "−"}${Math.abs(s)} с`, chkWhy: "Отличаются слова версии — проверьте, та ли это запись.",
  chkYes: "✓ Это он", chkNo: "✕ Не он", chkSkip: "Пропустить",
  chkHint: "<b>Это он</b> — если этот файл подходит вместо песни из плейлиста: та же песня, пусть и переизданная (Remastered) или короче (Radio Edit). Зелёное «длина та же» — почти наверняка та же запись. <b>Не он</b> — если это другая запись, которая вам не нужна (концертная, ремикс): выберете другую версию или оставите «Нет файла». Сомневаетесь — жмите «Это он»: песня будет играть на телефоне, а ответ можно вернуть.",
  chkBulk: (n, al) => `В альбоме «${al}» под вопросом ещё ${n} ${plural(n, ["песня", "песни", "песен"])} с тем же отличием.`, chkBulkYes: (n) => `Это они — все ${n}`,
  chkAlt: "Тогда какой?", chkAltLead: "Другие версии этой песни в коллекции:", chkAltNone: "Других версий этой песни в коллекции нет.", chkTake: "Взять этот",
  chkFind: "Найти в коллекции: исполнитель или название…", chkNoFile: "Такого файла у меня нет — «Нет файла»", chkCancel: "Отмена",
  chkDone: "Проверено", chkUndo: "Вернуть", chkToNone: "нет файла", chkToFile: "файл",
  chkFin: "Всё проверено", chkFinSub: "Ответы сохранены в коллекции (в облаке): другой компьютер и новый импорт Spotify их учтут. Изменить ответ — «Вернуть» в списке.",
  chkOpen: "Проверить эту песню",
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
  srcSpotify: "Spotify", srcSpotifySub: "Архив «Данные аккаунта»", srcFile: "M3U, CSV, текст", srcFileSub: "Из другого плеера, выгрузки или списком «Исполнитель — Название»",
  fiTitle: "Плейлист из файла или списка", fiLead: "Файл из другого плеера или выгрузки, или просто список песен. Каждая песня ищется в коллекции — как при импорте Spotify.",
  fiDrop: "Перетащите файл в окно", fiDropSub: ".m3u, .m3u8, .csv или .txt", fiChoose: "Выбрать файл",
  fiPaste: "Или вставьте список", fiPastePh: "Кино — Кукушка\nЗемфира — Хочешь?\n1. Сплин - Выхода нет 4:12", fiPasteGo: "Разобрать",
  fiPasteHint: "Одна песня в строке: «Исполнитель — Название». Номера, длительность и лишние строки («Explicit», «прослушиваний») программа уберёт сама.",
  fiWhereT: "Где взять файл", fiWhere: ["<b>AIMP, foobar2000, Winamp, VLC, MusicBee</b> — «Сохранить плейлист» → M3U8.", "<b>Плейлист Spotify сразу, без ожидания архива</b> — exportify.net → CSV.", "<b>Яндекс Музыка, Apple Music, YouTube Music</b> — TuneMyMusic или Soundiiz → CSV; или выделите песни на странице плейлиста и вставьте текстом.", "<b>Список от друга</b> — просто вставьте текст."],
  fiName: "Название плейлиста", fiFmt: "Формат", fiFrom: "похоже на", fiCols: "Столбцы", fiNone: "— нет —", fiPl: "Плейлист",
  fiArtist: "Исполнитель", fiTitleCol: "Название", fiAlbum: "Альбом", fiDur: "Длина", fiFile: "Путь к файлу", fiState: "В коллекции",
  fiOrder: "Порядок в строке", fiAT: "Исполнитель — Название", fiTA: "Название — Исполнитель", fiText: "вставленный список",
  fiLines: (n) => `${n} ${plural(n, ["строка", "строки", "строк"])}`, fiFirst: (n) => `Первые строки из ${n}:`,
  fiOk: "✓ есть", fiQ: "≈ под вопросом", fiNo: "нет файла",
  fiSum: (a, b, c) => `<span class="ok">✓ Найдено: ${a}</span><span class="q">≈ Под вопросом: ${b}</span><span class="no">Нет файла: ${c}</span>`,
  fiMany: (n) => `В файле ${n} ${plural(n, ["плейлист", "плейлиста", "плейлистов"])}:`,
  fiSkipped: (n) => `Пропущено строк, не похожих на песню: ${n}`, fiSame: (n) => `Плейлист «${n}» уже есть. Если песни те же — ничего не изменится; если другие — новый добавится рядом, с номером в названии.`,
  fiAdd: (n) => `Добавить плейлист «${n}»`, fiAddN: (n) => `Добавить ${n} ${plural(n, ["плейлист", "плейлиста", "плейлистов"])}`, fiReading: "Читаю…",
  fiAdded: (l) => `✓ Добавлено: ${l.map((x) => `«${x}»`).join(", ")}`, fiSameDone: (l) => `Без изменений — такие же уже есть: ${l.map((x) => `«${x}»`).join(", ")}`,
  fiOpen: "Открыть", fiCheck: "Проверить «под вопросом»", fiMore: "Ещё один файл",
  fiNoSongs: "Не нашлось ни одной песни. Для текста нужен вид «Исполнитель — Название», для CSV — столбец с названием.", fiNotPl: "Это не файл плейлиста: нужен .m3u, .m3u8, .csv или .txt.", fiBig: "Файл слишком большой (больше 20 МБ).",
  pgTitle: "Плагины", pgLead: "Плагины добавляют программе новые способы получить плейлисты: прочитать файл другого приложения или страницу сервиса, собрать плейлист из коллекции. Ставятся как моды в игре — перетащите файл в окно.",
  pgHow: "Как работают плагины", pgFolder: "Открыть папку плагинов", pgDrop: "Перетащите файл .melobox-plugin", pgDropSub: "или нажмите, чтобы выбрать. Папку со своим плагином тоже можно перетащить.",
  pgInstalled: "Установлены", pgBuiltIn: "встроенный", pgYours: "ваш", pgRemove: "Удалить", pgNone: "Других плагинов пока нет.",
  pgSpotify: "Плейлисты и «Любимые треки» из архива «Данные аккаунта»", pgFile: "M3U, CSV и списки «Исполнитель — Название»",
  pgKind: { importer: "импорт плейлистов", generator: "плейлисты из коллекции" },
  cFile: (l) => `файлы: ${l}`, cText: "текст", cUrl: (l) => `ссылки: ${l}`, cNet: (l) => `сеть: ${l}`, cColl: "коллекция: чтение", cNothing: "без доступа к сети",
  pgDev: "Режим разработчика", pgDevSub: "Показывает ваши плагины из папки и перетащенные папки. Плагин перечитывается при каждом запуске: сохранили файл — запускайте снова. Ниже — журнал.",
  pgLog: "Журнал", pgLogEmpty: "Пока пусто. Запустите плагин: «Плейлисты» → «+ Добавить плейлисты».", pgReload: "Обновить список",
  pgRmTitle: (n) => `Удалить плагин «${n}»?`, pgRmNote: "Плагин и его сохранённые настройки удалятся. Плейлисты, которые он добавил, останутся.",
  pgUnlinkNote: "Папка останется на месте — программа просто перестанет её показывать.",
  pgAskTitle: "Установить плагин?", pgAskUpd: (a, b) => `Обновление: ${a} → ${b}`, pgAskLead: "Плагин сможет:",
  pFile: (l) => `открывать файлы, которые вы выберете (${l})`, pText: "читать текст, который вы вставите", pUrl: (l) => `открывать ссылки на ${l}`,
  pNet: (l) => `обращаться к сайтам: ${l}`, pColl: "видеть список треков коллекции: названия, исполнителей, альбомы, годы, жанры, длительность", pNoNet: "в интернет он не ходит",
  pgAskNote: "Ключи облака и входы в аккаунты плагину недоступны никогда. Он ничего не удаляет и не загружает — только возвращает плейлисты, а добавлять ли их, решаете вы.",
  pgInstall: "Установить", pgOk: (n) => `Плагин «${n}» установлен. Он появился в «Плейлисты» → «+ Добавить плейлисты».`, pgLinked: "Папка добавлена, режим разработчика включён.",
  pgAuthor: "Автор", pgSite: "Сайт", pgNotPkg: "Сюда перетаскивают файл .melobox-plugin или папку со своим плагином.",
  plFile: (l) => `Перетащите файл (${l}) в окно`, plPaste: "Или вставьте текст", plPasteOnly: "Вставьте текст", plUrl: "Ссылка", plUrlGo: "Открыть",
  plGen: "Собрать плейлисты", plGenLead: "Плагин посмотрит на коллекцию и предложит плейлисты. Вы увидите их до того, как добавлять.",
  plSrc: "Откуда", plMany: (n) => `Плагин предлагает ${n} ${plural(n, ["плейлист", "плейлиста", "плейлистов"])}:`, plRunning: "Плагин работает…", plStop: "Остановить", plFrom: "плагин", plTracks: (n) => `${n} ${plural(n, ["песня", "песни", "песен"])}`,
  srcPlugins: "Плагины", srcPluginsSub: "Другие сервисы и форматы — плагинами", srcPluginsLink: "Плагины",
  mExportCsv: "Сохранить как CSV…", srcList: "Список", srcMore: "Другие сервисы", srcMoreSub: "позже — через плагины",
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
  noMusic: "В этой папке нет музыки: программа ищет FLAC, ALAC, MP3, AAC, Ogg, Opus и WAV, в том числе во вложенных папках.",
  scanningNote: "Читаю списки файлов во всех хранилищах, чтобы не загрузить второй раз то, что уже где-то есть. В большом хранилище это занимает до минуты. Можно отменить.",
  upFromColl: "Отдельные треки и альбомы можно загрузить из коллекции: фильтр «Только на ПК» →",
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
  stNew: "новый", stChg: "изменён", stOk: "в облаке", stElse: "в другом", stIn: (n) => `уже в ${n}`,
  fElse: "В другом хранилище", sElse: "уже в другом хранилище",
  othersSkip: (n, sz) => `${count(n)} ${plural(n, ["файл", "файла", "файлов"])} (${sz}) уже есть в другом хранилище — второй раз не загружаю.`,
  othersCopy: (n, sz) => `${count(n)} ${plural(n, ["файл", "файла", "файлов"])} (${sz}) уже есть в другом хранилище, но загрузятся и сюда — будет вторая копия.`,
  othersDoCopy: (to) => `Всё равно загрузить и в ${to}`,
  othersNoCopy: "Не загружать вторую копию",
  othersNone: (names) => `В других хранилищах (${names}) этих файлов нет.`,
  othersFailed: (name, e) => `Не удалось проверить ${name}: ${e}. Повторы в нём не отмечены.`,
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
  plUnsure: (n) => `Uncertain: ${n}. The title matched without version words (Remastered, Live…).`,
  chkStrip: (n) => `≈ Uncertain: ${n} — ${n === 1 ? "a song" : "songs"} matched not exactly (Remastered, Live…).`, chkGo: "Check",
  chkTitle: "Uncertain", chkLead: "The playlist's song and the file are close but not the same — usually another version (Remastered, Live, Radio Edit). Decide once: the program remembers the answer and won't ask again on the next import.",
  chkOf: (i, n) => `${i} of ${n}`, chkInPl: "In the playlist", chkInColl: "File in the collection", chkLists: "Playlists",
  chkSameLen: "same length", chkLen: (s) => `length ${s > 0 ? "+" : "−"}${Math.abs(s)} s`, chkWhy: "The version words differ — check it's the right recording.",
  chkYes: "✓ That's it", chkNo: "✕ Not it", chkSkip: "Skip",
  chkHint: "<b>That's it</b> — if this file will do instead of the playlist's song: the same song, even remastered or shorter (Radio Edit). A green “same length” almost surely means the same recording. <b>Not it</b> — if it's another recording you don't want (live, a remix): pick another version or leave it as “No file”. Not sure? Press “That's it”: the song plays on the phone, and the answer can be undone.",
  chkBulk: (n, al) => `${n} more uncertain ${n === 1 ? "song" : "songs"} in “${al}” with the same difference.`, chkBulkYes: (n) => `That's them — all ${n}`,
  chkAlt: "Which one, then?", chkAltLead: "Other versions of this song in the collection:", chkAltNone: "No other versions of this song in the collection.", chkTake: "Take this one",
  chkFind: "Find in the collection: artist or title…", chkNoFile: "I don't have it — “No file”", chkCancel: "Cancel",
  chkDone: "Checked", chkUndo: "Undo", chkToNone: "no file", chkToFile: "file",
  chkFin: "All checked", chkFinSub: "The answers are saved in the collection (in the cloud): another computer and a new Spotify import respect them. To change one, Undo it in the list.",
  chkOpen: "Check this song",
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
  srcSpotify: "Spotify", srcSpotifySub: "The “Account data” archive", srcFile: "M3U, CSV, text", srcFileSub: "From another player, an export or as “Artist — Title” lines",
  fiTitle: "A playlist from a file or a list", fiLead: "A file from another player or an export, or just a list of songs. Every song is looked up in the collection — the same as the Spotify import.",
  fiDrop: "Drop a file onto the window", fiDropSub: ".m3u, .m3u8, .csv or .txt", fiChoose: "Choose a file",
  fiPaste: "Or paste a list", fiPastePh: "Radiohead — Karma Police\nPortishead — Glory Box\n1. Air - La femme d'argent 7:11", fiPasteGo: "Read it",
  fiPasteHint: "One song per line: “Artist — Title”. Numbers, lengths and stray lines (“Explicit”, “plays”) are removed by the program.",
  fiWhereT: "Where to get a file", fiWhere: ["<b>AIMP, foobar2000, Winamp, VLC, MusicBee</b> — “Save playlist” → M3U8.", "<b>A Spotify playlist right away, without waiting for the archive</b> — exportify.net → CSV.", "<b>Apple Music, YouTube Music, Yandex Music</b> — TuneMyMusic or Soundiiz → CSV; or select the songs on the playlist page and paste them as text.", "<b>A list from a friend</b> — just paste the text."],
  fiName: "Playlist name", fiFmt: "Format", fiFrom: "looks like", fiCols: "Columns", fiNone: "— none —", fiPl: "Playlist",
  fiArtist: "Artist", fiTitleCol: "Title", fiAlbum: "Album", fiDur: "Length", fiFile: "File path", fiState: "In the collection",
  fiOrder: "Order in a line", fiAT: "Artist — Title", fiTA: "Title — Artist", fiText: "a pasted list",
  fiLines: (n) => `${n} ${n === 1 ? "line" : "lines"}`, fiFirst: (n) => `First lines of ${n}:`,
  fiOk: "✓ found", fiQ: "≈ uncertain", fiNo: "no file",
  fiSum: (a, b, c) => `<span class="ok">✓ Found: ${a}</span><span class="q">≈ Uncertain: ${b}</span><span class="no">No file: ${c}</span>`,
  fiMany: (n) => `${n} playlists in the file:`,
  fiSkipped: (n) => `Lines skipped as not songs: ${n}`, fiSame: (n) => `There is already a playlist “${n}”. Same songs — nothing changes; other songs — the new one is added next to it, with a number in the name.`,
  fiAdd: (n) => `Add the playlist “${n}”`, fiAddN: (n) => `Add ${n} playlists`, fiReading: "Reading…",
  fiAdded: (l) => `✓ Added: ${l.map((x) => `“${x}”`).join(", ")}`, fiSameDone: (l) => `No changes — the same ones are already here: ${l.map((x) => `“${x}”`).join(", ")}`,
  fiOpen: "Open", fiCheck: "Check the uncertain ones", fiMore: "Another file",
  fiNoSongs: "No songs found. Text needs “Artist — Title” lines; a CSV needs a title column.", fiNotPl: "Not a playlist file: it takes .m3u, .m3u8, .csv or .txt.", fiBig: "The file is too big (over 20 MB).",
  pgTitle: "Plugins", pgLead: "Plugins add new ways to get playlists: read another app's file or a service's page, build playlists from the collection. They install like game mods: drop a file onto the window.",
  pgHow: "How plugins work", pgFolder: "Open the plugins folder", pgDrop: "Drop a .melobox-plugin file", pgDropSub: "or click to choose one. You can drop a folder with your own plugin too.",
  pgInstalled: "Installed", pgBuiltIn: "built-in", pgYours: "yours", pgRemove: "Remove", pgNone: "No other plugins yet.",
  pgSpotify: "Playlists and Liked Songs from the “Account data” archive", pgFile: "M3U, CSV and “Artist — Title” lists",
  pgKind: { importer: "playlist import", generator: "playlists from the collection" },
  cFile: (l) => `files: ${l}`, cText: "text", cUrl: (l) => `links: ${l}`, cNet: (l) => `net: ${l}`, cColl: "collection: read", cNothing: "no network",
  pgDev: "Developer mode", pgDevSub: "Shows your own plugins from the folder and dropped folders. A plugin is read again on every run: save the file and run it again. The log is below.",
  pgLog: "Log", pgLogEmpty: "Empty so far. Run a plugin: Playlists → + Add playlists.", pgReload: "Refresh the list",
  pgRmTitle: (n) => `Remove the plugin “${n}”?`, pgRmNote: "The plugin and its saved settings are deleted. The playlists it added stay.",
  pgUnlinkNote: "The folder stays where it is: the program just stops showing it.",
  pgAskTitle: "Install this plugin?", pgAskUpd: (a, b) => `Update: ${a} → ${b}`, pgAskLead: "The plugin will be able to:",
  pFile: (l) => `open files you choose (${l})`, pText: "read text you paste", pUrl: (l) => `open links to ${l}`,
  pNet: (l) => `talk to these sites: ${l}`, pColl: "see the collection's track list: titles, artists, albums, years, genres, lengths", pNoNet: "it doesn't go online",
  pgAskNote: "Cloud keys and account sign-ins are never available to plugins. A plugin deletes and uploads nothing: it only returns playlists, and you decide whether to add them.",
  pgInstall: "Install", pgOk: (n) => `The plugin “${n}” is installed. Find it in Playlists → + Add playlists.`, pgLinked: "Folder added, developer mode is on.",
  pgAuthor: "Author", pgSite: "Website", pgNotPkg: "Drop a .melobox-plugin file here, or a folder with your own plugin.",
  plFile: (l) => `Drop a file (${l}) onto the window`, plPaste: "Or paste text", plPasteOnly: "Paste text", plUrl: "Link", plUrlGo: "Open",
  plGen: "Build playlists", plGenLead: "The plugin looks at the collection and suggests playlists. You see them before adding.",
  plSrc: "From", plMany: (n) => `The plugin suggests ${n} playlists:`, plRunning: "The plugin is working…", plStop: "Stop", plFrom: "plugin", plTracks: (n) => `${n} ${n === 1 ? "song" : "songs"}`,
  srcPlugins: "Plugins", srcPluginsSub: "Other services and formats, through plugins", srcPluginsLink: "Plugins",
  mExportCsv: "Save as CSV…", srcList: "List", srcMore: "Other services", srcMoreSub: "later, through plugins",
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
  noMusic: "There is no music in this folder: the program looks for FLAC, ALAC, MP3, AAC, Ogg, Opus and WAV, subfolders included.",
  scanningNote: "Reading every storage's file list, so nothing already somewhere is uploaded twice. In a big storage it takes up to a minute. You can cancel.",
  upFromColl: "Single tracks and albums can be uploaded from the collection: the “PC only” filter →",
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
  stNew: "new", stChg: "changed", stOk: "in cloud", stElse: "elsewhere", stIn: (n) => `already in ${n}`,
  fElse: "In another storage", sElse: "already in another storage",
  othersSkip: (n, sz) => `${count(n)} ${n === 1 ? "file" : "files"} (${sz}) are already in another storage: they aren't uploaded a second time.`,
  othersCopy: (n, sz) => `${count(n)} ${n === 1 ? "file" : "files"} (${sz}) are already in another storage but will be uploaded here too, as a second copy.`,
  othersDoCopy: (to) => `Upload them to ${to} anyway`,
  othersNoCopy: "Don't upload a second copy",
  othersNone: (names) => `The other storages (${names}) don't have these files.`,
  othersFailed: (name, e) => `Couldn't check ${name}: ${e}. Copies there aren't marked.`,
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
  version: "", pg: null, pgHelp: false, pgMsg: "", pgErr: "", // plugins: the list (PluginsView), the help page, a message
  fi: null, fiText: "", // a playlist from a file or a list: request, preview, result; the pasted text
  chk: null, chkNo: false, chkQ: "", chkDone: 0, // uncertain matches: the song shown, "not it" open, search, answered now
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
    ${item("plugins", T.pgTitle)}
    <div class="foot">${S.version ? `v${esc(S.version)}` : ""}</div>`;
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
  // Adding or editing a storage: "← Storages" on top, like the other nested pages (only when there
  // is a list to go back to).
  const crumb = (S.add || S.edit) && S.cols.storages.length ? `<div class="crumb"><button class="back" data-act="addBack">← ${T.cloud}</button></div>` : "";
  const head = `<h1>${T.cloudTitle}</h1>${crumb}`;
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
const statusText = { new: T.stNew, chg: T.stChg, ok: T.stOk, else: T.stElse };
// "in B2, Yandex Disk": the other storages that already have the file.
const othersText = (it) => (it.others || []).map(stName).join(", ");
const LIMIT = 400;

// The files grouped by their folder (album), like in the cloud; the common top folder is left out.
function fileList() {
  const dirOf = (k) => k.slice(0, Math.max(0, k.lastIndexOf("/")));
  const items = S.plan.items.filter((it) => S.filter === "all" || it.status === S.filter)
    .sort((x, y) => collator.compare(dirOf(x.key), dirOf(y.key)) || collator.compare(x.key, y.key)); // a folder's files together
  const keys = S.plan.items.map((it) => it.key);
  const top = keys.length && keys.every((k) => k.indexOf("/") > 0 && k.slice(0, k.indexOf("/")) === keys[0].slice(0, keys[0].indexOf("/"))) ? keys[0].indexOf("/") + 1 : 0;
  let dir = null, rows = "";
  for (const it of items.slice(0, LIMIT)) {
    const k = it.key.slice(top), cut = k.lastIndexOf("/");
    const d = cut > 0 ? k.slice(0, cut) : "";
    if (d !== dir) {
      dir = d;
      if (d) rows += `<div class="frow dir"><span>📁</span><span class="k" title="${esc(d)}">${esc(d)}</span><span></span><span></span></div>`;
    }
    const name = k.slice(cut + 1);
    rows += `<div class="frow"><span></span><span class="k" title="${esc(it.key)}">${esc(name)}</span><span class="sz">${size(it.size)}</span><span class="st ${it.status}" title="${esc(othersText(it))}">${it.status === "else" ? T.stIn(othersText(it)) : statusText[it.status]}</span></div>`;
  }
  return `<div class="files">${rows}${items.length > LIMIT ? `<div class="frow"><span></span><span class="k muted">${T.more(count(items.length - LIMIT))}</span></div>` : ""}</div>`;
}

function filters() {
  const kinds = [["all", T.fAll], ["new", T.fNew], ["chg", T.fChg], ["ok", T.fOk]];
  if (S.plan.items.some((it) => it.status === "else")) kinds.push(["else", T.fElse]);
  return `<div class="chips">${kinds.map(([k, t]) =>
    `<button class="chip" data-filter="${k}" aria-pressed="${S.filter === k}">${t}</button>`).join("")}</div>`;
}

// Where the files go: the storages to choose from (only before the upload starts), the folder and
// how a file is named in the cloud.
function toRow(choose) {
  const one = S.cols.storages.length < 2;
  const to = one ? `<span class="mono">${esc(stName(S.upTo))}</span>` : `<span class="row" style="gap:6px">${S.cols.storages.map((x) => {
    const f = freeOf(x.id);
    return `<button class="chip" data-upto="${x.id}" aria-pressed="${S.upTo === x.id}" ${choose ? "" : "disabled"}>${x.main ? "★ " : ""}${esc(x.name || kindName(x.kind))}${f != null ? `<span class="n">${T.stFree(size(f))}</span>` : ""}</button>`;
  }).join("")}</span>`;
  return `<span>${T.upTo}</span>${to}`;
}

function where(choose) {
  return `<div class="kv where" style="align-items:center">${toRow(choose)}<span>${T.folder}</span><span class="mono">${esc(S.plan.root)}</span>
    ${S.plan.example ? `<span>${T.asKey}</span><span class="mono">${esc(stName(S.upTo))}: ${esc(S.plan.example)}</span>` : ""}</div>`;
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
    return head + `<div class="card" style="padding:16px 20px"><div class="kv where" style="align-items:center;margin:0">${toRow(true)}</div></div>
      <div class="drop" data-act="choose">${ICON_FOLDER}<b>${T.drop}</b><span>${T.or}</span>
      <button class="btn" type="button">${T.choose}</button><span class="hint">${T.dropHint}</span></div>
      ${S.scanError ? `<div class="error">${esc(S.scanError)}</div>` : ""}
      <p class="hint" style="margin-top:14px">${T.upFromColl} <a href="#" class="link" data-go="collection">${T.collection}</a></p>`;
  }
  if (S.step === "scanning") {
    return head + `<div class="card"><h2>${T.scanning}</h2><div class="bar indet"><i></i></div><div class="mono muted">${esc(S.scanRoot || "")} → ${esc(stName(S.upTo))}</div>
      <p class="hint">${T.scanningNote}</p><div class="row" style="margin-top:12px"><button class="btn ghost" data-act="scanCancel">${T.cancel}</button></div></div>`;
  }
  const p = S.plan;
  if (S.step === "ready") {
    const stats = `<div class="stats"><div class="stat new"><b>${count(p.new)}</b><span>${T.sNew}</span></div>
      <div class="stat chg"><b>${count(p.changed)}</b><span>${T.sChg}</span></div>
      <div class="stat ok"><b>${count(p.inCloud)}</b><span>${T.sOk}</span></div>
      ${p.others && !p.copy ? `<div class="stat else"><b>${count(p.others)}</b><span>${T.sElse}</span></div>` : ""}
      <div class="stat"><b>${count(p.items.length)}</b><span>${T.sAll} · ${size(p.allBytes)}</span></div></div>`;
    // The other storages: what they already have (not uploaded twice unless asked) and which ones
    // couldn't be read (then that check is missing).
    const names = (p.checked || []).map(stName).join(", ");
    const othersNote = p.others ? `<div class="status ${p.copy ? "" : "warn"}" style="margin:0 0 14px;display:block">
        ${p.copy ? T.othersCopy(p.others, size(p.othersBytes)) : T.othersSkip(p.others, size(p.othersBytes))}
        <div class="row" style="margin-top:8px"><button class="btn ghost" data-act="copyOthers">${p.copy ? T.othersNoCopy : T.othersDoCopy(stName(S.upTo))}</button></div></div>`
      : names ? `<p class="hint" style="margin:0 0 12px">${T.othersNone(names)}</p>` : "";
    const failedNote = (p.failed || []).map((f) => `<div class="status warn" style="margin:0 0 10px" title="${esc(f.error)}">${esc(T.othersFailed(stName(f.id), f.error))}</div>`).join("");
    const free = freeOf(S.upTo);
    const noFit = free != null && p.upBytes > free ? `<div class="status err" style="margin:0 0 14px">${esc(T.upNoFit(stName(S.upTo), size(p.upBytes), size(free)))}</div>` : "";
    return head + `<div class="card">${where(true)}${noFit}${stats}${othersNote}${failedNote}${filters()}${fileList()}
      ${p.changed ? `<p class="note">${T.chgNote}</p>` : ""}
      <div class="row" style="margin-top:16px">${p.upFiles ? `<button class="btn" data-act="start">${T.start(count(p.upFiles), size(p.upBytes))} → ${esc(stName(S.upTo))}</button>` : `<span class="muted">${T.nothing}</span>`}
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
        <div class="files">${failed.map((f) => `<div class="frow"><span></span><span class="k" title="${esc(f.key)}">${esc(f.key)}</span><span class="st err" style="grid-column:span 2" title="${esc(f.error)}">${esc(f.error)}</span></div>`).join("")}</div>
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
  return head + `<div class="card">${body}</div><div class="card">${where(false)}</div>`;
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
    ${t.unsure ? `<span class="k">≈ ${T.inPl}</span><span>${esc(t.wanted)}<br><span class="hint">${T.unsure}</span>
      ${S.coll.unsure.some((u) => u.trackId === t.id) ? `<br><button class="btn small" data-act="chkTrack" data-id="${esc(t.id)}" style="margin-top:6px">${T.chkOpen}</button>` : ""}</span>` : ""}</div>`;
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
const SOURCE = { spotify: "Spotify", melobox: "Melobox", m3u: "M3U", csv: "CSV", text: T.srcList };
// A plugin's playlists have the source "plugin:<id>": shown by the plugin's name while it is there.
const srcName = (p) => {
  if (SOURCE[p.source]) return SOURCE[p.source];
  const id = p.source.startsWith("plugin:") ? p.source.slice(7) : "";
  const x = id && S.pg && S.pg.plugins.find((q) => q.id === id);
  return id ? `🧩 ${esc(x ? x.name : id)}` : esc(p.source);
};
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
  if (S.csub === "check") return viewCheck(c);
  if (S.csub === "file") return head + fileImport(c);
  if (S.pl >= 0 && c.playlists[S.pl]) return playlistPage(c, S.pl);

  const add = `<div class="row" style="margin-bottom:16px"><button class="btn" data-act="addPl">${T.addPl}</button>
    <span class="hint">${T.plMakeHint}</span></div>`;
  if (!c.playlists.length) return head + add + `<div class="card"><p class="muted" style="margin:0">${T.plEmpty}</p></div>`;
  const cards = c.playlists.map((p, i) => {
    const k = plInfo(c, p);
    const parts = [k.phone && `<span class="st2 c-cloud">${T.nPhone(count(k.phone))}</span>`,
      k.pc && `<span class="st2 c-pc">${T.nPc(count(k.pc))}</span>`,
      k.none && `<span class="st2 c-none">${T.nNone(count(k.none))}</span>`].filter(Boolean).join("");
    return `<div class="plcard" data-plopen="${i}"><span class="plname">${p.source === "melobox" ? "♫" : p.source === "spotify" ? "🎧" : p.source.startsWith("plugin:") ? "🧩" : "📄"} ${esc(plName(p))}</span>
      ${menuButton(i)}<span class="muted plmeta">${plMeta(p, k)}</span><span class="plparts">${parts}</span></div>`;
  }).join("");
  return head + toast() + add + checkStrip(c) + `<div class="plcards">${cards}</div>` + savedNote(c);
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
    `<button data-act="mExportCsv">${T.mExportCsv}</button>`,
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
  if (k.unsure) lines.push(`<p class="row spread"><span class="hint">≈ ${T.plUnsure(count(k.unsure))}</span>
    ${c.unsure.length ? `<button class="btn ghost small" data-act="chkGo">${T.chkGo}</button>` : ""}</p>`);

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

// ---------- Uncertain matches: one song at a time ----------
function checkStrip(c) {
  return c.unsure.length ? `<div class="chkstrip"><span>${T.chkStrip(count(c.unsure.length))}</span><button class="btn small" data-act="chkGo">${T.chkGo}</button></div>` : "";
}

const mmss = (ms) => { const s = Math.round(ms / 1000); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };
const fileKeyOf = (t) => (t.cloud && t.cloud.key) || (t.pc && t.pc.key) || "";
const wordsOf = (s) => (s || "").toLowerCase().split(/[\s()[\],.\-–—:;!?"']+/).filter(Boolean);
// The words of b that a doesn't have are marked.
function markNew(a, b) {
  const have = new Set(wordsOf(a));
  return (b || "").split(/(\s+)/).map((w) => (w.trim() && wordsOf(w).some((x) => !have.has(x)) ? `<mark>${esc(w)}</mark>` : esc(w))).join("");
}

// What a track is to a person choosing it: where it is, its format and path.
function fileFacts(t) {
  const where = [t.cloud && `☁ ${esc(S.cols.storages.length > 1 ? stName(t.cloud.store) : T.inCloud.split(":")[0])}`, t.pc && "💻"].filter(Boolean).join(" · ");
  return `<span class="muted">${where}${t.format ? ` · ${esc(t.format.toUpperCase())}` : ""}</span><span class="mono">${esc(fileKeyOf(t))}</span>`;
}

function viewCheck(c) {
  const head = `<div class="crumb">${back(T.allPl)}</div><h1>${T.chkTitle}</h1><p class="lead">${T.chkLead}</p>`;
  const byId = new Map(c.tracks.map((t) => [t.id, t]));
  const byKey = new Map(c.tracks.flatMap((t) => [t.cloud && [t.cloud.key, t], t.pc && [t.pc.key, t]].filter(Boolean)));
  const done = c.choices.length ? `<div class="chkdone"><h3>${T.chkDone}: ${count(c.choices.length)}</h3>${c.choices.slice().reverse().map((x) => {
    const t = x.file && byKey.get(x.file);
    const to = !x.file ? T.chkToNone : t ? `${esc(t.title)}${t.album ? ` · ${esc(t.album)}` : ""}` : `${T.chkToFile} ${esc(x.file)}`;
    return `<div class="chkrow"><span class="${x.file ? "v-yes" : "v-no"}">${x.file ? "✓" : "✕"}</span>
      <span class="el">${esc(x.artist)} — ${esc(x.title)} <span class="muted">→ ${to}</span></span><a href="#" data-act="chkUndo" data-song="${esc(x.song)}">${T.chkUndo}</a></div>`;
  }).join("")}</div>` : "";
  if (!c.unsure.length) return head + `<div class="card"><h2>✓ ${T.chkFin}</h2><p class="hint">${T.chkFinSub}</p>${done}</div>`;

  let at = c.unsure.findIndex((u) => u.song === S.chk);
  if (at < 0) at = 0;
  const u = c.unsure[at];
  S.chk = u.song;
  const t = byId.get(u.trackId) || {};
  const total = c.unsure.length + S.chkDone;
  const pos = S.chkDone + 1;
  const dd = u.durationMs && t.durationMs ? Math.round((t.durationMs - u.durationMs) / 1000) : null;
  const len = dd === null ? "" : ` · ${Math.abs(dd) <= 2 ? `<span class="same">${T.chkSameLen}</span>` : `<span class="off">${T.chkLen(dd)}</span>`}`;
  const album = t.album && u.album && t.album.toLowerCase() !== u.album.toLowerCase() ? `<mark>${esc(t.album)}</mark>` : esc(t.album || "");
  // Others of the same album, unsure the same way: one answer for all.
  const same = t.album ? c.unsure.filter((x) => { const y = byId.get(x.trackId); return y && y.album === t.album && (y.albumArtist || y.artist) === (t.albumArtist || t.artist); }) : [];
  const bulk = same.length > 1 && !S.chkNo ? `<div class="chkbulk"><span>${T.chkBulk(same.length - 1, esc(t.album))}</span><button class="btn small" data-act="chkBulk">${T.chkBulkYes(same.length)}</button></div>` : "";
  const q = S.chkQ.trim().toLowerCase();
  const found = q ? c.tracks.filter((x) => x.state !== "none" && x.id !== u.trackId && match(x, q)).slice(0, 8) : [];
  const opt = (x) => `<div class="chkopt"><span><b>${esc(x.title)}</b> · <span class="muted">${esc(x.artist || "")}${x.album ? ` · ${esc(x.album)}` : ""}${x.durationMs ? ` · ${mmss(x.durationMs)}` : ""}</span><br>${fileFacts(x)}</span>
    <button class="btn small" data-act="chkTake" data-id="${esc(x.id)}">${T.chkTake}</button></div>`;
  const others = u.others.map((id) => byId.get(id)).filter(Boolean);
  const alt = S.chkNo ? `<div class="chkalt"><h3>${T.chkAlt}</h3><p class="hint" style="margin:0 0 6px">${others.length ? T.chkAltLead : T.chkAltNone}</p>
    ${others.map(opt).join("")}
    <input type="search" id="chkq" placeholder="${esc(T.chkFind)}" value="${esc(S.chkQ)}">
    ${found.map(opt).join("")}
    <div class="chkbtns"><button class="btn ghost small" data-act="chkNoFile">${T.chkNoFile}</button><button class="btn ghost small" data-act="chkCancel">${T.chkCancel}</button></div></div>` : "";
  return head + `<div class="card">
    <div class="chktop"><b>≈ ${T.chkOf(pos, total)}</b><div class="bar"><i style="width:${(pos - 1) / total * 100}%"></i></div></div>
    <div class="chkcmp">
      <div><span class="k">🎧 ${T.chkInPl}</span><span class="t">${esc(u.title)}</span><span>${esc(u.artist)}</span>
        <span class="muted">${esc(u.album || "")}${u.durationMs ? ` · ${mmss(u.durationMs)}` : ""}</span>
        <span class="muted" style="margin-top:6px">${T.chkLists}: ${u.playlists.map((i) => esc(plName(c.playlists[i]))).join(", ")}</span></div>
      <div><span class="k">♪ ${T.chkInColl}</span><span class="t">${markNew(u.title, t.title)}</span><span>${esc(t.artist || "")}</span>
        <span class="muted">${album}${t.durationMs ? ` · ${mmss(t.durationMs)}` : ""}${len}</span>${fileFacts(t)}</div>
    </div>
    <p class="chkwhy">${T.chkWhy}</p>
    ${S.chkNo ? "" : `<div class="chkbtns"><button class="btn" data-act="chkYes">${T.chkYes}<kbd>Y</kbd></button><button class="btn ghost" data-act="chkNo">${T.chkNo}<kbd>N</kbd></button>
      <span style="flex:1"></span>${c.unsure.length > 1 ? `<button class="btn ghost small" data-act="chkSkip">${T.chkSkip}<kbd>→</kbd></button>` : ""}</div>
      <p class="chkhint">${T.chkHint}</p>${bulk}`}
    ${alt}${done}</div>`;
}

// Sends answers; the song just answered leaves the list and the next one shows.
async function answer(list) {
  try {
    S.coll = normColl(await Decide(list));
    S.chkDone += list.length;
  } catch (err) { say(esc(String(err))); }
  S.chkNo = false; S.chkQ = ""; S.chk = null;
  render();
}
const unsureNow = () => S.coll.unsure.find((u) => u.song === S.chk) || S.coll.unsure[0];
const choiceOf = (u, file) => ({ song: u.song, artist: u.artist, title: u.title, file });

function addPlaylists() {
  return `<div class="crumb">${back(T.allPl)}</div><div class="card"><h2>${T.addPlTitle}</h2><p class="hint" style="margin:-4px 0 14px">${T.addPlLead}</p>
    <div class="tiles">${pgOn("spotify") ? `<button class="tile" data-act="spotify"><b>🎧 ${T.srcSpotify}</b><span>${T.srcSpotifySub}</span></button>` : ""}
      <button class="tile" data-act="fromColl"><b>♫ ${T.srcColl}</b><span>${T.srcCollSub}</span></button>
      ${pgOn("file") ? `<button class="tile" data-act="fileImp"><b>📄 ${T.srcFile}</b><span>${T.srcFileSub}</span></button>` : ""}
      ${usablePlugins().map((p) => `<button class="tile" data-plrun="${esc(p.id)}"><b>${p.iconPng ? `<img src="${p.iconPng}" alt="" style="width:18px;height:18px;vertical-align:-3px">` : esc(p.icon)} ${esc(p.name)}</b><span>${esc(p.description)}</span></button>`).join("")}</div>
    <p class="hint" style="margin:12px 0 0">🧩 ${T.srcPluginsSub}: <a href="#" data-go="plugins">${T.srcPluginsLink}</a></p></div>`;
}

// ---------- Plugins ----------
const lang = ru ? "ru" : "en";
const pgOn = (id) => !S.pg || !S.pg.off.includes(id);
// The plugins that can run now: installed (or the user's own in developer mode), on, not broken.
const usablePlugins = () => (S.pg ? S.pg.plugins.filter((p) => !p.error && pgOn(p.id)) : []);

async function loadPlugins() {
  try {
    const v = await Plugins(lang);
    v.plugins = v.plugins || []; v.off = v.off || []; v.log = v.log || [];
    S.pg = v;
  } catch (err) {
    S.pg = { plugins: [], off: [], log: [], dev: false, root: "" };
    S.pgErr = String(err);
  }
}

const list = (l) => l.join(", ");
const exts = (p) => p.files.map((e) => "." + e).join(" ");

// Short labels of what a plugin may do (the list), and the full sentences (the install question).
function pgChips(p) {
  const c = [];
  if (p.input.includes("file")) c.push(T.cFile(p.files.join(" ")));
  if (p.input.includes("text")) c.push(T.cText);
  if (p.input.includes("url")) c.push(T.cUrl(list(p.urls)));
  p.net.forEach((h) => c.push(T.cNet(h)));
  if (p.collection) c.push(T.cColl);
  if (!p.net.length) c.push(T.cNothing);
  return c;
}
function pgPerms(p) {
  const c = [];
  if (p.input.includes("file")) c.push(T.pFile(exts(p)));
  if (p.input.includes("text")) c.push(T.pText);
  if (p.input.includes("url")) c.push(T.pUrl(list(p.urls)));
  if (p.net.length) c.push(T.pNet(list(p.net)));
  else c.push(T.pNoNet);
  if (p.collection) c.push(T.pColl);
  return c;
}
const pgIcon = (p) => p.iconPng ? `<img src="${p.iconPng}" alt="">` : esc(p.icon);

function viewPlugins() {
  if (S.pgHelp) return pluginHelp();
  const g = S.pg || { plugins: [], off: [], log: [], dev: false };
  const sw = (id, label) => `<button class="switch" role="switch" aria-label="${esc(label)}" aria-checked="${pgOn(id)}" data-pgon="${esc(id)}"></button>`;
  const built = [["spotify", "🎧", "Spotify", T.pgSpotify, [T.cFile("zip")]], ["file", "📄", "M3U · CSV · " + T.srcList, T.pgFile, [T.cFile("m3u m3u8 csv txt"), T.cText]]]
    .map(([id, ic, name, d, chips]) => `<div class="plug ${pgOn(id) ? "" : "off"}"><div class="ic">${ic}</div>
      <div><b>${esc(name)}</b> <span class="tag">${T.pgBuiltIn}</span><div class="hint">${d}</div><div class="perm">${chips.map((x) => `<span>${esc(x)}</span>`).join("")}</div></div>
      <div class="row" style="flex-wrap:nowrap">${sw(id, name)}</div></div>`).join("");
  const rows = g.plugins.map((p) => `<div class="plug ${pgOn(p.id) && !p.error ? "" : "off"}"><div class="ic">${pgIcon(p)}</div>
      <div><b>${esc(p.name)}</b>${p.version ? ` <span class="tag">${esc(p.version)}</span>` : ""}${p.yours ? ` <span class="tag">${T.pgYours}</span>` : ""}
        <div class="hint">${p.kind ? `${T.pgKind[p.kind]} · ` : ""}${esc(p.description || "")}${p.author ? ` · ${T.pgAuthor}: ${esc(p.author)}` : ""}${p.homepage ? ` · <a href="#" data-url="${esc(p.homepage)}">${T.pgSite}</a>` : ""}</div>
        ${p.error ? `<div class="perr">${esc(p.error)}</div>` : `<div class="perm">${pgChips(p).map((x) => `<span>${esc(x)}</span>`).join("")}</div>`}
        ${p.yours ? `<div class="hint mono" style="font-size:11px;margin-top:4px;user-select:text">${esc(p.dir)}</div>` : ""}</div>
      <div class="row" style="flex-wrap:nowrap"><button class="btn ghost small" data-pgrm="${esc(p.id)}">${T.pgRemove}</button>${p.error ? "" : sw(p.id, p.name)}</div></div>`).join("");
  const log = g.log.length ? g.log.map((l) => `<span class="${l.error ? "e" : ""}">[${l.time}] ${esc(l.plugin)}: ${esc(l.text)}</span>`).join("\n") : `<span class="muted">${T.pgLogEmpty}</span>`;
  return `<h1>${T.pgTitle}</h1><p class="lead">${T.pgLead}</p>
    <div class="row" style="margin:-8px 0 18px"><button class="btn" data-act="pgHelp">📖 ${T.pgHow}</button><button class="btn ghost" data-act="pgFolder">${T.pgFolder}</button></div>
    ${S.pgMsg ? `<div class="toast">${esc(S.pgMsg)}</div>` : ""}${S.pgErr ? `<div class="error" style="margin-bottom:14px">${esc(S.pgErr)}</div>` : ""}
    <div class="drop" data-act="pgChoose" style="padding:22px;margin-bottom:18px">${ICON_FOLDER}<b>${T.pgDrop}</b><span class="hint">${T.pgDropSub}</span></div>
    <div class="card"><h2>${T.pgInstalled}</h2>${built}${rows || `<p class="hint" style="margin:14px 0 0">${T.pgNone}</p>`}</div>
    <div class="card"><label class="check" style="margin:0"><input type="checkbox" ${g.dev ? "checked" : ""} data-pgdev><span>${T.pgDev}<small>${T.pgDevSub}</small></span></label>
      ${g.dev ? `<h2 style="margin:16px 0 4px;font-size:15px">${T.pgLog}</h2><pre class="code plog" id="plog">${log}</pre><button class="btn ghost small" data-act="pgReload">${T.pgReload}</button>` : ""}</div>`;
}

const GUIDE = "https://github.com/cepheil/melobox/tree/main/desktop/plugins";
function pluginHelp() {
  const back = `<p><a href="#" data-act="pgHelp">← ${T.pgTitle}</a></p>`;
  const code = `{
  "id": "my-list",
  "api": 1,
  "kind": "importer",
  "version": "0.1.0",
  "name": { "en": "My list", "ru": "Мой список" },
  "description": { "en": "Lines “Artist — Title”.", "ru": "Строки «Исполнитель — Название»." },
  "input": ["file", "text"],
  "files": ["txt"],
  "permissions": {}
}`;
  const js = `exports.importFrom = async function (input, mb) {
  const tracks = [], skipped = [];
  for (const line of mb.text.lines(await input.text())) {
    const song = mb.text.artistTitle(line);
    if (song) tracks.push(song); else skipped.push(line);
  }
  mb.log(\`\${tracks.length} songs\`);
  return { playlists: [{ name: input.name || "My list", tracks }], skipped };
};`;
  const cli = `melobox.exe plugin check my-list
melobox.exe plugin run my-list --file songs.txt
melobox.exe plugin pack my-list`;
  return ru ? `${back}<h1>Как работают плагины</h1>
<p class="lead">Плагин — маленькая программа на JavaScript, которую Melobox запускает у себя внутри, в песочнице. Он получает только то, что вы ему дали (файл, текст, ссылку), и сайты из своего списка, и только возвращает плейлисты — дальше всё как при обычном импорте: совпадения, «под вопросом», телефон.</p>
<div class="card"><h2>Установить готовый плагин</h2><ol class="steps">
<li>Скачайте файл <span class="mono">.melobox-plugin</span>.</li>
<li>Перетащите его в окно Melobox или нажмите «Перетащите файл .melobox-plugin» на этом экране и выберите его.</li>
<li>Посмотрите, что он сможет делать, и нажмите «Установить».</li>
<li>Запуск: «Плейлисты» → «+ Добавить плейлисты» → плитка плагина.</li></ol>
<p class="hint">Выключить — переключатель, удалить — «Удалить». Ключи облака и входы в аккаунты плагинам недоступны никогда.</p></div>
<div class="card help"><h2 style="margin-top:0">Написать свой</h2>
<p>Создайте папку в папке плагинов (кнопка «Открыть папку плагинов») — её имя равно <span class="mono">id</span> — и включите «Режим разработчика». Или перетащите свою папку в окно на этом экране.</p>
<p><b>plugin.json</b></p><pre class="code">${esc(code)}</pre><p><b>main.js</b></p><pre class="code">${esc(js)}</pre>
<p>Проверка и запуск из командной строки (печатает JSON — удобно для скриптов и ИИ-агентов):</p><pre class="code">${esc(cli)}</pre>
<p>Полное описание API 1 — объект <span class="mono">mb</span>, запросы в сеть, лимиты, примеры — и короткая инструкция для ИИ-агентов (<span class="mono">AGENTS.md</span>): <a href="#" data-url="${GUIDE}">${GUIDE.replace("https://", "")}</a>. Дайте агенту эту ссылку и опишите, откуда брать плейлисты.</p></div>`
  : `${back}<h1>How plugins work</h1>
<p class="lead">A plugin is a small JavaScript program that Melobox runs inside itself, in a sandbox. It gets only what you give it (a file, text, a link) and the sites on its list, and it only returns playlists — the rest is like any import: matching, uncertain songs, the phone.</p>
<div class="card"><h2>Install a plugin</h2><ol class="steps">
<li>Download a <span class="mono">.melobox-plugin</span> file.</li>
<li>Drop it onto the Melobox window, or click “Drop a .melobox-plugin file” on this screen and choose it.</li>
<li>Check what it will be able to do and click Install.</li>
<li>Run it: Playlists → + Add playlists → the plugin's tile.</li></ol>
<p class="hint">Turn it off with the switch, remove it with Remove. Cloud keys and account sign-ins are never available to plugins.</p></div>
<div class="card help"><h2 style="margin-top:0">Write your own</h2>
<p>Create a folder in the plugins folder (the “Open the plugins folder” button) named as the <span class="mono">id</span>, and turn on Developer mode. Or drop your folder onto the window on this screen.</p>
<p><b>plugin.json</b></p><pre class="code">${esc(code)}</pre><p><b>main.js</b></p><pre class="code">${esc(js)}</pre>
<p>Check and run from the command line (prints JSON, handy for scripts and AI agents):</p><pre class="code">${esc(cli)}</pre>
<p>The full API 1 — the <span class="mono">mb</span> object, network requests, limits, examples — and a short brief for AI agents (<span class="mono">AGENTS.md</span>): <a href="#" data-url="${GUIDE}">${GUIDE.replace("https://", "")}</a>. Give an agent this link and say where the playlists come from.</p></div>`;
}

// A package dropped or chosen: ask before installing.
async function openPackage(path) {
  S.screen = "plugins"; S.pgHelp = false; S.pgMsg = ""; S.pgErr = "";
  try {
    const info = await InspectPlugin(path, lang);
    S.modal = { kind: "plugin", path, info, error: "" };
  } catch (err) { S.pgErr = String(err); }
  render();
}

function pluginModal(m) {
  const p = m.info;
  return `<div class="modal" data-act="mClose"><div class="card"><h2>${T.pgAskTitle}</h2>
    <p style="margin:0 0 4px"><b>${pgIcon(p)} ${esc(p.name)}</b> <span class="tag">${esc(p.version)}</span></p>
    <p class="hint" style="margin:0 0 10px">${esc(p.description)}${p.author ? ` · ${esc(p.author)}` : ""}</p>
    ${p.installed ? `<p class="hint" style="margin:0 0 10px">${T.pgAskUpd(esc(p.installed), esc(p.version))}</p>` : ""}
    <p class="hint" style="margin:0 0 6px">${T.pgAskLead}</p>
    <ul class="steps" style="margin-bottom:12px">${pgPerms(p).map((x) => `<li>${esc(x)}</li>`).join("")}</ul>
    <p class="note" style="margin-bottom:16px">${T.pgAskNote}</p>${m.error ? `<div class="error">${esc(m.error)}</div>` : ""}
    <div class="row"><button class="btn" data-act="pgInstall">${T.pgInstall}</button><button class="btn ghost" data-act="mClose">${T.cancel}</button></div></div></div>`;
}

// The start of a plugin run: what the user gives it (an importer) or one button (a generator).
function pluginStart(f) {
  const p = f.plugin;
  const err = f.error ? `<div class="error" style="margin-top:12px">${esc(f.error)}</div>` : "";
  const head = `<h2>${pgIcon(p)} ${esc(p.name)}</h2><p class="hint" style="margin:-4px 0 14px">${esc(p.description)}</p>`;
  if (f.busy) {
    const g = f.progress;
    const pct = g && g.total ? Math.min(100, Math.floor((g.done / g.total) * 100)) : 0;
    return `<div class="card">${head}<h2 style="font-size:15px">${T.plRunning}${g && g.total ? ` · ${count(g.done)} / ${count(g.total)}` : ""}</h2>
      <div class="bar ${g && g.total ? "" : "indet"}"><i style="${g && g.total ? `width:${pct}%` : ""}"></i></div>
      <div class="row" style="margin-top:14px"><button class="btn ghost" data-act="plStop">${T.plStop}</button></div></div>`;
  }
  if (p.kind === "generator") {
    return `<div class="card">${head}<p class="hint">${T.plGenLead}</p><div class="row" style="margin-top:12px"><button class="btn" data-act="plGo" data-k="gen">${T.plGen}</button></div>${err}</div>`;
  }
  const ways = [];
  if (p.input.includes("file")) ways.push(`<div class="drop" data-act="plChoose">${ICON_FOLDER}<b>${T.plFile(esc(exts(p)))}</b><button class="btn small" type="button">${T.fiChoose}</button></div>`);
  if (p.input.includes("text")) ways.push(`<div class="fi-paste"><b>${p.input.includes("file") ? T.plPaste : T.plPasteOnly}</b><textarea id="fitext">${esc(S.fiText)}</textarea>
    <button class="btn small" style="margin-top:8px" data-act="plGo" data-k="text">${T.fiPasteGo}</button></div>`);
  const url = p.input.includes("url") ? `<div style="margin-top:14px"><b>${T.plUrl}</b> <span class="hint">${esc(list(p.urls))}</span>
    <div class="fi-url" style="margin-top:6px"><input type="text" id="plurl" placeholder="https://${esc(p.urls[0] || "")}/…" value="${esc(f.url || "")}"><button class="btn small" data-act="plGo" data-k="url">${T.plUrlGo}</button></div></div>` : "";
  return `<div class="card">${head}${ways.length ? `<div class="fi-ways" style="${ways.length === 1 ? "grid-template-columns:1fr" : ""}">${ways.join("")}</div>` : ""}${url}${err}</div>`;
}

function startPlugin(id) {
  const p = usablePlugins().find((x) => x.id === id);
  if (!p) return;
  S.screen = "playlists"; S.csub = "file"; S.pl = -1;
  S.fi = { req: {}, view: null, busy: false, error: "", name: "", done: null, plugin: p, url: "" };
  render();
}

// ---------- A playlist from a file (M3U, CSV) or a pasted list ----------
function fileImport(c) {
  const f = S.fi;
  const crumb = `<div class="crumb">${back(T.addPlTitle)}</div>`;
  const err = f.error ? `<div class="error" style="margin-top:12px">${esc(f.error)}</div>` : "";
  if (f.done) {
    const open = f.done.added.length === 1 ? c.playlists.findIndex((p) => p.name === f.done.added[0]) : -1;
    return crumb + `<div class="card">${f.done.added.length ? `<h2>${esc(T.fiAdded(f.done.added))}</h2>` : ""}
      ${f.done.same.length ? `<p class="hint">${esc(T.fiSameDone(f.done.same))}</p>` : ""}
      <div class="row" style="margin-top:14px">${open >= 0 ? `<button class="btn" data-plopen="${open}">${T.fiOpen}</button>` : ""}
      ${c.unsure.length ? `<button class="btn ghost" data-act="chkGo">${T.fiCheck}</button>` : ""}${f.plugin ? `<button class="btn ghost" data-plrun="${esc(f.plugin.id)}">${T.back}</button>` : `<button class="btn ghost" data-act="fileImp">${T.fiMore}</button>`}</div></div>`;
  }
  if (f.plugin && (!f.view || f.busy)) return crumb + pluginStart(f);
  if (!f.view) {
    return crumb + `<div class="card"><h2>${T.fiTitle}</h2><p class="hint" style="margin:-4px 0 14px">${T.fiLead}</p>
      <div class="fi-ways">
        <div class="drop" data-act="fiChoose">${ICON_FOLDER}<b>${T.fiDrop}</b><span class="hint">${T.fiDropSub}</span><button class="btn small" type="button">${T.fiChoose}</button></div>
        <div class="fi-paste"><b>${T.fiPaste}</b><textarea id="fitext" placeholder="${esc(T.fiPastePh)}">${esc(S.fiText)}</textarea>
          <p class="hint" style="margin:6px 0 8px">${T.fiPasteHint}</p><button class="btn small" data-act="fiPaste" ${f.busy ? "disabled" : ""}>${f.busy ? T.fiReading : T.fiPasteGo}</button></div>
      </div>${err}
      <div class="fi-where"><b>${T.fiWhereT}</b><ul>${T.fiWhere.map((x) => `<li>${x}</li>`).join("")}</ul></div></div>`;
  }
  const v = f.view, one = v.playlists.length === 1;
  const kind = f.plugin ? `${pgIcon(f.plugin)} ${T.plFrom} «${esc(f.plugin.name)}»` : { m3u: "M3U", csv: "CSV", text: "" }[v.kind];
  const fmt = [kind, v.file && esc(v.file), f.plugin ? T.plTracks(count(v.lines)) : T.fiLines(count(v.lines))].filter(Boolean).join(" · ") + (v.from ? ` · <span class="muted">${T.fiFrom} ${esc(v.from)}</span>` : v.kind === "text" ? ` · <span class="muted">${T.fiText}</span>` : "");
  let how = "";
  if (v.kind === "csv" && v.columns) {
    const sel = (k, label) => `<label>${label}<select data-ficol="${k}"><option value="-1">${T.fiNone}</option>${v.header.map((h, i) => `<option value="${i}" ${v.columns[k] === i ? "selected" : ""}>${esc(h)}</option>`).join("")}</select></label>`;
    how = `<span>${T.fiCols}</span><div class="fi-map">${sel("artist", T.fiArtist)}${sel("title", T.fiTitleCol)}${sel("album", T.fiAlbum)}${sel("duration", T.fiDur)}${sel("file", T.fiFile)}${sel("playlist", T.fiPl)}</div>`;
  } else if (v.kind === "text") {
    const tf = !!f.req.titleFirst;
    how = `<span>${T.fiOrder}</span><span class="seg2"><button aria-pressed="${!tf}" data-act="fiOrder" data-tf="0">${T.fiAT}</button><button aria-pressed="${tf}" data-act="fiOrder" data-tf="1">${T.fiTA}</button></span>`;
  }
  const st = { ok: `<span class="ok">${T.fiOk}</span>`, unsure: `<span class="q">${T.fiQ}</span>`, none: `<span class="no">${T.fiNo}</span>` };
  const p0 = v.playlists[0] || { rows: [], total: 0, found: 0, unsure: 0, none: 0, name: "" };
  const total = (k) => v.playlists.reduce((n, p) => n + p[k], 0);
  const name = one ? f.name : "";
  const same = one && c.playlists.some((p) => p.name.toLowerCase() === name.trim().toLowerCase());
  const songs = total("total");
  return crumb + `<div class="card"><h2>${f.plugin ? `${pgIcon(f.plugin)} ${esc(f.plugin.name)}` : T.fiTitle}</h2>
    <div class="fi-kv">${one ? `<span>${T.fiName}</span><input type="text" id="finame" value="${esc(name)}">` : ""}
      <span>${f.plugin ? T.plSrc : T.fiFmt}</span><span>${fmt}</span>${how}</div>
    ${one ? "" : `<p class="hint" style="margin:0 0 6px">${f.plugin ? T.plMany(v.playlists.length) : T.fiMany(v.playlists.length)}</p><ul class="fi-pls">${v.playlists.map((p) => `<li><b>${esc(p.name)}</b> · ${T.songs(p.total)}</li>`).join("")}</ul>`}
    ${p0.rows.length ? `<p class="hint" style="margin:0 0 6px">${T.fiFirst(count(p0.total))}</p>
    <table class="fi-tbl"><tr><th>${T.fiArtist}</th><th>${T.fiTitleCol}</th><th>${T.fiAlbum}</th><th>${T.fiDur}</th><th>${T.fiState}</th></tr>
      ${p0.rows.map((r) => `<tr><td>${esc(r.artist || "")}</td><td>${esc(r.title || "")}</td><td class="muted">${esc(r.album || "")}</td><td class="muted">${r.durationMs ? mmss(r.durationMs) : ""}</td><td>${st[r.state]}</td></tr>`).join("")}</table>` : ""}
    <div class="fi-sum">${T.fiSum(count(total("found")), count(total("unsure")), count(total("none")))}</div>
    ${v.skippedN ? `<div class="fi-bad">${T.fiSkipped(count(v.skippedN))}: ${v.skipped.map((x) => `<code>${esc(x)}</code>`).join(", ")}${v.skippedN > v.skipped.length ? " …" : ""}</div>` : ""}
    ${same ? `<div class="fi-same">${esc(T.fiSame(name.trim()))}</div>` : ""}${err}
    <div class="row" style="margin-top:16px"><button class="btn" data-act="fiAdd" ${songs && !f.busy && (!one || name.trim()) ? "" : "disabled"}>${esc(one ? T.fiAdd(name.trim()) : T.fiAddN(v.playlists.length))}</button>
      ${f.plugin ? `<button class="btn ghost" data-plrun="${esc(f.plugin.id)}">${T.back}</button>` : `<button class="btn ghost" data-act="fileImp">${T.back}</button>`}</div></div>`;
}

const IMPORT_ERR = { "no songs": () => T.fiNoSongs, "not a playlist file": () => T.fiNotPl, "the file is too big": () => T.fiBig };
const importErr = (err) => (IMPORT_ERR[String(err)] || (() => String(err)))();

async function fiPreview() {
  const f = S.fi;
  f.busy = true; f.error = ""; f.progress = null; render();
  try {
    const v = f.plugin ? await RunPlugin({ ...f.req, id: f.plugin.id, lang }) : await PreviewImport(f.req);
    v.playlists = v.playlists || []; v.skipped = v.skipped || []; v.header = v.header || [];
    if (!v.playlists.some((p) => p.total)) { f.view = null; f.error = T.fiNoSongs; }
    else {
      if (!f.view || f.name === "" || f.req.path !== f.lastPath) f.name = v.playlists.length === 1 ? v.playlists[0].name : "";
      f.view = v; f.lastPath = f.req.path;
      if (v.kind === "csv" && v.columns) f.req.columns = { ...v.columns };
    }
  } catch (err) { f.view = null; f.error = importErr(err); }
  f.busy = false;
  render();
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
  if (m.kind === "plugin") return pluginModal(m);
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
// Leaves adding or editing a storage (a sign-in in progress is cancelled).
async function leaveAdd() {
  await CancelYandex(); await CancelSignIn();
  S.add = ""; S.edit = ""; S.yd = null; S.signin = null; S.cloudError = ""; S.ro = false;
}

// Stops comparing a folder with the cloud and goes back to choosing one.
function cancelScan() {
  CancelScan();
  scanRun++;
  S.step = "empty"; S.scanRoot = ""; S.scanError = "";
}

function goBack() {
  if (S.modal) { S.modal = null; render(); return; }
  if (S.menu >= 0) { S.menu = -1; render(); return; }
  if (S.screen === "plugins" && S.pgHelp) { S.pgHelp = false; render(); return; }
  if (S.screen === "playlists") {
    if (S.csub === "spotify") S.csub = "add";
    else if (S.csub === "check" && S.chkNo) { S.chkNo = false; S.chkQ = ""; }
    else if (S.csub === "file" && S.fi.busy) return;
    else if (S.csub === "file" && (S.fi.view || S.fi.done)) { S.fi.view = null; S.fi.done = null; S.fi.error = ""; }
    else if (S.csub === "file") S.csub = "add";
    else if (S.csub) S.csub = "";
    else if (S.pl >= 0) S.pl = -1;
    else return;
  } else if (S.screen === "collection" && S.group) S.group = null;
  else if (S.screen === "cloud" && (S.add || S.edit) && S.cols.storages.length) { leaveAdd().then(render); return; }
  else if (S.screen === "upload" && S.step === "ready") { S.step = "empty"; S.plan = null; }
  else if (S.screen === "upload" && S.step === "scanning") cancelScan();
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
const normColl = (c) => c && { ...c, tracks: c.tracks || [], playlists: c.playlists || [], unsure: c.unsure || [], choices: c.choices || [] };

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
  app.innerHTML = `<aside class="side">${side()}</aside><main>${({ collection: viewCollection, playlists: viewPlaylists, upload: viewUpload, cloud: viewCloud, phone: viewPhone, plugins: viewPlugins })[S.screen]()}</main>${modal()}`;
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

let scanRun = 0; // the comparison whose answer counts

async function scan(folder) {
  if (!folder) return;
  const run = ++scanRun;
  S.screen = "upload"; S.step = "scanning"; S.scanRoot = folder; S.scanError = ""; S.filter = "all";
  render();
  try {
    const plan = await Scan(folder, S.upTo || mainId());
    if (run !== scanRun) return; // cancelled or replaced meanwhile
    S.plan = plan; S.step = "ready";
  } catch (err) {
    if (run !== scanRun) return;
    const e = String(err);
    S.step = "empty"; S.scanError = e === "cancelled" ? "" : e === "no music" ? T.noMusic : e;
  }
  render();
}

app.addEventListener("click", async (e) => {
  const go = e.target.closest("[data-go]"), act = e.target.closest("[data-act]"), flt = e.target.closest("[data-filter]");
  if (go) {
    if (go.dataset.go === S.screen) { // the menu item again: back to its top
      S.group = null; S.pl = -1; S.csub = ""; S.pgHelp = false;
      if (S.screen === "cloud" && (S.add || S.edit) && S.cols.storages.length) await leaveAdd();
      if (S.screen === "upload" && S.step === "ready") { S.step = "empty"; S.plan = null; }
      if (S.screen === "upload" && S.step === "scanning") cancelScan();
    }
    S.screen = go.dataset.go; S.open = null; S.menu = -1; render();
    if ((S.screen === "collection" || S.screen === "playlists") && !S.coll && S.cstep !== "building" && (S.src.musicFolder || S.src.clouds)) buildCollection();
    if (S.screen === "cloud" || S.screen === "upload") loadUsage();
    if (S.screen === "plugins") { S.pgMsg = ""; S.pgErr = ""; if (go.dataset.go === "plugins") S.pgHelp = false; loadPlugins().then(render); }
    return;
  }
  const link = e.target.closest("a[data-url]");
  if (link) { e.preventDefault(); BrowserOpenURL(link.dataset.url); return; }
  const pgon = e.target.closest("[data-pgon]"), pgrm = e.target.closest("[data-pgrm]"), plrun = e.target.closest("[data-plrun]");
  if (pgon) { await SetPluginOn(pgon.dataset.pgon, !pgOn(pgon.dataset.pgon)); await loadPlugins(); render(); return; }
  if (plrun) { e.preventDefault(); startPlugin(plrun.dataset.plrun); return; }
  if (pgrm) {
    const p = S.pg.plugins.find((x) => x.id === pgrm.dataset.pgrm);
    S.modal = { kind: "confirm", title: esc(T.pgRmTitle(p.name)), note: p.linked ? T.pgUnlinkNote : T.pgRmNote, ok: T.pgRemove, then: async () => {
      try { await RemovePlugin(p.id); S.pgErr = ""; } catch (err) { S.pgErr = String(err); }
      await loadPlugins();
    } };
    render();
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
    case "scanCancel": cancelScan(); render(); break;
    case "copyOthers":
      try { S.plan = await CopyOthers(!S.plan.copy); } catch (err) { S.scanError = String(err); }
      render(); break;
    case "pgHelp": S.pgHelp = !S.pgHelp; render(); break;
    case "pgFolder": try { await OpenPluginsFolder(); } catch (err) { S.pgErr = String(err); render(); } break;
    case "pgChoose": { const path = await ChoosePluginPackage(); if (path) openPackage(path); break; }
    case "pgReload": S.pgMsg = ""; S.pgErr = ""; await loadPlugins(); render(); break;
    case "pgInstall": {
      const m = S.modal;
      try {
        await InstallPlugin(m.path);
        S.modal = null; S.pgMsg = T.pgOk(m.info.name); S.pgErr = "";
        await loadPlugins();
      } catch (err) { m.error = String(err); }
      render();
      break;
    }
    case "plChoose": { const path = await ChoosePluginFile(S.fi.plugin.id); if (path) { S.fi.req = { kind: "file", path }; fiPreview(); } break; }
    case "plGo": {
      const k = act.dataset.k;
      if (k === "gen") S.fi.req = {};
      else if (k === "text") { if (!S.fiText.trim()) break; S.fi.req = { kind: "text", text: S.fiText }; }
      else { S.fi.url = ($("plurl") || {}).value || ""; if (!S.fi.url.trim()) break; S.fi.req = { kind: "url", url: S.fi.url.trim() }; }
      fiPreview();
      break;
    }
    case "plStop": StopPlugin(); break;
    case "fileImp": S.screen = "playlists"; S.csub = "file"; S.pl = -1; S.fi = { req: {}, view: null, busy: false, error: "", name: "", done: null }; render(); break;
    case "fiChoose": { const path = await ChooseImportFile(); if (path) { S.fi.req = { path }; fiPreview(); } break; }
    case "fiPaste": if (S.fiText.trim()) { S.fi.req = { text: S.fiText, name: ru ? "Мой список" : "My list" }; fiPreview(); } break;
    case "fiOrder": S.fi.req.titleFirst = act.dataset.tf === "1"; fiPreview(); break;
    case "fiAdd": {
      const f = S.fi;
      f.busy = true; f.error = ""; render();
      try {
        const d = await AddImport(f.view.playlists.length === 1 ? f.name.trim() : "");
        S.coll = normColl(d.coll);
        f.done = { added: d.added || [], same: d.same || [] };
        if (S.fiText && f.req.text) S.fiText = "";
      } catch (err) { f.error = importErr(err); }
      f.busy = false;
      render();
      break;
    }
    case "chkGo": S.screen = "playlists"; S.csub = "check"; S.pl = -1; S.chk = null; S.chkNo = false; S.chkQ = ""; S.chkDone = 0; render(); break;
    case "chkTrack": { const u = S.coll.unsure.find((x) => x.trackId === act.dataset.id); S.screen = "playlists"; S.csub = "check"; S.pl = -1; S.chk = u && u.song; S.chkNo = false; S.chkQ = ""; S.chkDone = 0; render(); break; }
    case "chkYes": { const u = unsureNow(); if (u) answer([choiceOf(u, u.fileKey)]); break; }
    case "chkNo": S.chkNo = true; render(); setTimeout(() => $("chkq") && $("chkq").focus(), 0); break;
    case "chkCancel": S.chkNo = false; S.chkQ = ""; render(); break;
    case "chkNoFile": { const u = unsureNow(); if (u) answer([choiceOf(u, "")]); break; }
    case "chkTake": { const u = unsureNow(), t = S.coll.tracks.find((x) => x.id === act.dataset.id); if (u && t) answer([choiceOf(u, fileKeyOf(t))]); break; }
    case "chkBulk": {
      const u = unsureNow(), t = S.coll.tracks.find((x) => x.id === u.trackId);
      const same = S.coll.unsure.filter((x) => { const y = S.coll.tracks.find((z) => z.id === x.trackId); return y && y.album === t.album && (y.albumArtist || y.artist) === (t.albumArtist || t.artist); });
      answer(same.map((x) => choiceOf(x, x.fileKey)));
      break;
    }
    case "chkSkip": { const l = S.coll.unsure, i = l.findIndex((x) => x.song === S.chk); S.chk = l[(Math.max(0, i) + 1) % l.length].song; S.chkNo = false; S.chkQ = ""; render(); break; }
    case "chkUndo": e.preventDefault(); try { S.coll = normColl(await Undecide(act.dataset.song)); S.chkDone = Math.max(0, S.chkDone - 1); } catch (err) { say(esc(String(err))); } render(); break;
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
    case "mExport": case "mExportCsv": {
      const p = S.coll.playlists[S.menu];
      S.menu = -1;
      render();
      try {
        const x = await (act.dataset.act === "mExportCsv" ? ExportCSV : ExportM3U8)(p.id);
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
    case "addBack": await leaveAdd(); render(); break;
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
  if (e.key === "Escape" && (S.modal || !(e.target instanceof HTMLInputElement && e.target.value))) { goBack(); return; }
  // Uncertain matches: Y / N / → (and the same keys on a Russian layout).
  if (S.screen !== "playlists" || S.csub !== "check" || S.modal || e.target instanceof HTMLInputElement || e.ctrlKey || e.altKey || e.metaKey) return;
  const act = { y: "chkYes", "н": "chkYes", n: "chkNo", "т": "chkNo", ArrowRight: "chkSkip" }[e.key.length === 1 ? e.key.toLowerCase() : e.key];
  const b = act && document.querySelector(`[data-act="${act}"]`);
  if (b) { e.preventDefault(); b.click(); }
});

app.addEventListener("change", async (e) => {
  const col = e.target.dataset && e.target.dataset.ficol;
  if (e.target.hasAttribute && e.target.hasAttribute("data-pgdev")) { await SetPluginDev(e.target.checked); await loadPlugins(); render(); return; }
  if (col && S.fi) { S.fi.req.columns = { ...S.fi.req.columns, [col]: Number(e.target.value) }; fiPreview(); return; }
  const lim = e.target.dataset && e.target.dataset.stlimit;
  if (!lim) return;
  try { await SetLimit(lim, Math.max(0, Number(e.target.value) || 0)); await loadStorages(); loadUsage(); } catch (err) { say(esc(String(err))); render(); }
});

app.addEventListener("input", (e) => {
  if (e.target.id === "plName" && S.modal) { S.modal.value = e.target.value; return; } // survives a re-render
  if (e.target.dataset && e.target.dataset.rk) { const r = (S.rk[e.target.dataset.rk] ||= {}); r[e.target.dataset.f] = e.target.value; return; }
  if (e.target.id === "pqname") { S.pqName = e.target.value; return; }
  if (e.target.id === "fitext") { S.fiText = e.target.value; return; }
  if (e.target.id === "finame" && S.fi) {
    S.fi.name = e.target.value;
    const b = document.querySelector('[data-act="fiAdd"]');
    if (b) { b.textContent = T.fiAdd(S.fi.name.trim()); b.disabled = !S.fi.name.trim(); }
    return;
  }
  if (e.target.id !== "cq" && e.target.id !== "pq" && e.target.id !== "chkq") return;
  const id = e.target.id;
  if (id === "cq") { S.q = e.target.value; S.picked.clear(); } else if (id === "chkq") S.chkQ = e.target.value; else S.pq = e.target.value;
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
  if (!dir && /\.melobox-plugin$/i.test(path)) { openPackage(path); return; }
  if (S.screen === "plugins") {
    if (dir) LinkPluginFolder(path).then(async () => { S.pgMsg = T.pgLinked; S.pgErr = ""; await loadPlugins(); render(); }, (err) => { S.pgErr = String(err); render(); });
    else { S.pgErr = T.pgNotPkg; render(); }
    return;
  }
  if (S.screen === "playlists" && S.csub === "file" && S.fi.plugin) {
    if (!dir && !S.fi.busy && !S.fi.view && S.fi.plugin.input.includes("file")) { S.fi.req = { kind: "file", path }; fiPreview(); }
    return;
  }
  if (S.screen === "playlists" && S.csub === "spotify") { if (!S.importing) importSpotify(path); return; }
  if (S.screen === "playlists" && S.csub === "file") { if (!dir && !S.fi.busy) { S.fi.req = { path }; S.fi.done = null; fiPreview(); } return; }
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
EventsOn("pluginlog", (l) => {
  if (!S.pg) return;
  S.pg.log = [...S.pg.log, l].slice(-300);
  if (S.screen === "plugins" && S.pg.dev && !S.pgHelp && !S.modal) {
    render();
    const el = document.getElementById("plog");
    if (el) el.scrollTop = el.scrollHeight;
  }
});
EventsOn("pluginprogress", (g) => { if (S.fi && S.fi.busy && S.fi.plugin) { S.fi.progress = g; render(); } });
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
  await loadPlugins();
  S.version = await Version();
  render();
  if (S.screen === "collection" && (S.src.musicFolder || S.src.clouds)) buildCollection();
})();
