package settings

import (
	"encoding/json"
	"os"
)

// Prefs are the program's ordinary settings (prefs.json): nothing secret.
type Prefs struct {
	MusicFolder string `json:"musicFolder,omitempty"` // the folder the collection reads
}

func LoadPrefs() Prefs {
	var p Prefs
	if f, err := path("prefs.json"); err == nil {
		if b, err := os.ReadFile(f); err == nil {
			_ = json.Unmarshal(b, &p)
		}
	}
	return p
}

func SavePrefs(p Prefs) error {
	f, err := path("prefs.json")
	if err != nil {
		return err
	}
	b, err := json.MarshalIndent(p, "", "  ")
	if err != nil {
		return err
	}
	tmp := f + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, f)
}
