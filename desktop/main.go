// Melobox for Windows: uploads the music collection to the user's own R2 bucket and makes the
// read-only connection QR for the phone. Wails: Go backend, the window is HTML/CSS in WebView2.
package main

import (
	"embed"
	"os"

	"github.com/wailsapp/wails/v2"
	"github.com/wailsapp/wails/v2/pkg/options"
	"github.com/wailsapp/wails/v2/pkg/options/assetserver"
	"github.com/wailsapp/wails/v2/pkg/options/windows"
)

//go:embed all:frontend/dist
var assets embed.FS

func main() {
	if isPluginCLI() {
		useConsole()
		os.Exit(pluginCLI(os.Args[2:]))
	}
	app := NewApp()
	err := wails.Run(&options.App{
		Title:     "Melobox",
		Width:     980,
		Height:    700,
		MinWidth:  760,
		MinHeight: 560,
		AssetServer: &assetserver.Options{
			Assets: assets,
		},
		// Brand "ink" color: no white flash before the page paints.
		BackgroundColour: &options.RGBA{R: 11, G: 10, B: 20, A: 1},
		OnStartup:        app.startup,
		// Folders dropped on the window arrive in App.startup's OnFileDrop.
		DragAndDrop: &options.DragAndDrop{EnableFileDrop: true, DisableWebViewDrop: true},
		Bind:             []interface{}{app},
		Windows: &windows.Options{
			Theme: windows.SystemDefault,
		},
	})
	if err != nil {
		println("Error:", err.Error())
	}
}
