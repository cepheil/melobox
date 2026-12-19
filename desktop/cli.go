package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"strings"

	"melobox.app/desktop/internal/plugins"
)

const cliUsage = `usage:
  melobox.exe plugin check <folder>
  melobox.exe plugin run <folder> (--file <path> | --text <text> | --url <link> | --tracks <tracks.json>) [--lang en|ru]
  melobox.exe plugin pack <folder>`

// pluginCLI is "melobox.exe plugin …" for plugin authors and AI agents: JSON on stdout, exit code 0
// when everything is fine (desktop/plugins/README.md, "Try it, debug it").
func pluginCLI(args []string) int {
	out := map[string]any{}
	code := run(args, out)
	// "ok" first, the rest in a fixed order: easy to read for people and agents.
	var b strings.Builder
	b.WriteString("{\n  \"ok\": " + fmt.Sprint(code == 0))
	for _, k := range []string{"error", "line", "plugin", "package", "result", "log"} {
		v, ok := out[k]
		if !ok {
			continue
		}
		var j strings.Builder
		enc := json.NewEncoder(&j)
		enc.SetEscapeHTML(false) // "R&B" stays readable
		enc.SetIndent("  ", "  ")
		_ = enc.Encode(v)
		b.WriteString(",\n  \"" + k + "\": " + strings.TrimSuffix(j.String(), "\n"))
	}
	b.WriteString("\n}\n")
	os.Stdout.WriteString(b.String())
	return code
}

func run(args []string, out map[string]any) int {
	fail := func(err error) int {
		var pe *plugins.Error
		if errors.As(err, &pe) {
			out["error"] = pe.Msg
			if pe.Line > 0 {
				out["line"] = pe.Line
			}
		} else {
			out["error"] = err.Error()
		}
		return 1
	}
	if len(args) < 2 {
		out["error"] = cliUsage
		return 2
	}
	cmd, dir := args[0], args[1]
	switch cmd {
	case "check":
		m, src, err := plugins.Load(dir, true)
		if err != nil {
			return fail(err)
		}
		if err := plugins.Check(m, src); err != nil {
			return fail(err)
		}
		out["plugin"] = plugins.InfoOf(m, "en")
		return 0
	case "pack":
		p, err := plugins.Pack(dir)
		if err != nil {
			return fail(err)
		}
		out["package"] = p
		return 0
	case "run":
	default:
		out["error"] = cliUsage
		return 2
	}
	m, src, err := plugins.Load(dir, true)
	if err != nil {
		return fail(err)
	}
	log := []string{}
	out["log"] = &log
	env := plugins.Env{Lang: "en", Version: version, Log: func(l string) { log = append(log, l) }}
	var in *plugins.Input
	rest := args[2:]
	for i := 0; i < len(rest); i++ {
		flag := rest[i]
		if i+1 >= len(rest) {
			out["error"] = flag + " needs a value\n" + cliUsage
			return 2
		}
		val := rest[i+1]
		i++
		switch flag {
		case "--lang":
			env.Lang = val
		case "--file":
			b, err := os.ReadFile(val)
			if err != nil {
				return fail(err)
			}
			in = &plugins.Input{Kind: "file", Path: val, Data: b}
		case "--text":
			in = &plugins.Input{Kind: "text", Text: val}
		case "--url":
			in = &plugins.Input{Kind: "url", URL: val}
		case "--tracks":
			b, err := os.ReadFile(val)
			if err != nil {
				return fail(err)
			}
			var tracks []plugins.CollTrack
			if err := json.Unmarshal(b, &tracks); err != nil {
				return fail(fmt.Errorf("%s: %v (the format of mb.collection.tracks())", val, err))
			}
			env.Tracks = func() []plugins.CollTrack { return tracks }
		default:
			out["error"] = "unknown " + flag + "\n" + cliUsage
			return 2
		}
	}
	if m.Kind == "importer" && in == nil {
		out["error"] = "an importer needs --file, --text or --url"
		return 2
	}
	if m.Kind == "generator" && env.Tracks == nil {
		out["error"] = "a generator needs --tracks <tracks.json>"
		return 2
	}
	res, err := plugins.Run(context.Background(), m, src, in, env)
	if err != nil {
		return fail(err)
	}
	out["result"] = res
	return 0
}

// isPluginCLI tells whether the program was started as "melobox.exe plugin …".
func isPluginCLI() bool {
	return len(os.Args) > 1 && strings.EqualFold(os.Args[1], "plugin")
}
