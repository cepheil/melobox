// Melobox for Windows. The window speaks English, Russian when Windows is in Russian.
import "./style.css";
import logo from "../../../site/assets/logo.svg";
import { MakeInvite } from "../wailsjs/go/main/App";

const ru = (navigator.language || "").toLowerCase().startsWith("ru");
const T = ru ? {
  upload: "Загрузка", phone: "QR для телефона", soon: "скоро",
  title: "Подключить телефон",
  lead: "Вставьте ключ только на чтение — Melobox на телефоне отсканирует QR-код. Ключи никуда не отправляются и не сохраняются.",
  address: "Адрес S3 или Account ID", addressHint: "https://<id>.r2.cloudflarestorage.com — можно с /бакетом на конце",
  bucket: "Бакет", key: "Access Key ID", secret: "Secret Access Key", name: "Название коллекции (необязательно)",
  make: "Показать QR", clear: "Очистить", empty: "Здесь появится QR-код",
  scan: "Melobox → Настройки → Облако → Сканировать QR", copy: "Скопировать строку", copied: "Скопировано",
  warn: "Только ключ на чтение: ключ с правом записи телефону не нужен.",
} : {
  upload: "Upload", phone: "Phone QR", soon: "soon",
  title: "Connect a phone",
  lead: "Paste a read-only key and scan the QR code with Melobox on the phone. The keys are not sent anywhere and not saved.",
  address: "S3 address or Account ID", addressHint: "https://<id>.r2.cloudflarestorage.com — may end with /bucket",
  bucket: "Bucket", key: "Access Key ID", secret: "Secret Access Key", name: "Collection name (optional)",
  make: "Show QR", clear: "Clear", empty: "The QR code appears here",
  scan: "Melobox → Settings → Cloud → Scan QR", copy: "Copy the text", copied: "Copied",
  warn: "Read-only key only: the phone never needs a key that can write.",
};
document.documentElement.lang = ru ? "ru" : "en";

const esc = (s) => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]);
const field = (id, label, hint, secret) =>
  `<label>${label}<input id="${id}" spellcheck="false" autocomplete="off"${secret ? ' type="password"' : ""}>` +
  (hint ? `<span class="hint">${esc(hint)}</span>` : "") + `</label>`;

document.querySelector("#app").innerHTML = `
  <aside class="side">
    <div class="brand"><img src="${logo}" alt=""><span class="wordmark">melobox</span></div>
    <button class="nav" disabled>${T.upload}<span class="soon">${T.soon}</span></button>
    <button class="nav" aria-current="page">${T.phone}</button>
    <div class="foot">v0.1.0</div>
  </aside>
  <main>
    <h1>${T.title}</h1>
    <p class="lead">${T.lead}</p>
    <div class="grid">
      <form class="card" id="form">
        ${field("address", T.address, T.addressHint)}
        ${field("bucket", T.bucket)}
        ${field("key", T.key)}
        ${field("secret", T.secret, "", true)}
        ${field("name", T.name)}
        <div class="error" id="error" role="alert"></div>
        <div class="row">
          <button class="btn" type="submit">${T.make}</button>
          <button class="btn ghost" type="reset">${T.clear}</button>
        </div>
        <p class="note">${T.warn}</p>
      </form>
      <div class="qr" id="qr"><div class="empty">${T.empty}</div></div>
    </div>
  </main>`;

const $ = (id) => document.getElementById(id);
const value = (id) => $(id).value.trim();
let text = "";

$("form").addEventListener("submit", async (e) => {
  e.preventDefault();
  $("error").textContent = "";
  try {
    const r = await MakeInvite(value("address"), value("bucket"), value("key"), value("secret"), value("name"));
    text = r.text;
    $("qr").innerHTML = `<div class="frame"><img src="${r.qr}" alt="QR"></div>
      <div class="hint">${T.scan}</div>
      <button class="btn ghost" id="copy" type="button">${T.copy}</button>`;
    $("copy").addEventListener("click", async () => {
      await navigator.clipboard.writeText(text);
      $("copy").textContent = T.copied;
    });
  } catch (err) {
    $("error").textContent = String(err);
  }
});
$("form").addEventListener("reset", () => {
  text = "";
  $("error").textContent = "";
  $("qr").innerHTML = `<div class="empty">${T.empty}</div>`;
});
