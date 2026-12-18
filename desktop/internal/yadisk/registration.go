package yadisk

import "os"

// Melobox's registration in Yandex OAuth (https://oauth.yandex.ru/client/new, "Для доступа к API
// или отладки"; permissions "Яндекс Диск REST API": чтение всего Диска, запись в любом месте на
// Диске). The ID and secret are not kept in the source: the release build gets them with
//
//	-ldflags "-X melobox.app/desktop/internal/yadisk.clientID=… -X melobox.app/desktop/internal/yadisk.clientSecret=…"
//
// and a local build may take MELOBOX_YANDEX_ID / MELOBOX_YANDEX_SECRET from the environment.
// A desktop program can't really hide a secret from its user; the device-code sign-in still
// needs Yandex's approval on Yandex's own page, so the secret alone gives nobody a Disk.
// Without them the window offers only S3-compatible storages.
var clientID, clientSecret string

// Melobox is the registered app (empty ID when it isn't).
var Melobox = func() App {
	id, secret := clientID, clientSecret
	if id == "" {
		id, secret = os.Getenv("MELOBOX_YANDEX_ID"), os.Getenv("MELOBOX_YANDEX_SECRET")
	}
	return App{ClientID: id, ClientSecret: secret}
}()

// Registered tells whether Yandex Disk can be offered.
func Registered() bool { return Melobox.ClientID != "" }
