package main

import (
	_ "embed"
	"encoding/json"
)

//go:embed wails.json
var wailsJSON []byte

// version is the program's version, from wails.json (the one the build stamps into the exe).
var version = func() string {
	var w struct {
		Info struct {
			ProductVersion string `json:"productVersion"`
		} `json:"info"`
	}
	_ = json.Unmarshal(wailsJSON, &w)
	return w.Info.ProductVersion
}()

// Version is the program's version, for the window.
func (a *App) Version() string { return version }
