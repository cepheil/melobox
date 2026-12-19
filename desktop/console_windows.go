package main

import (
	"os"
	"syscall"
)

// useConsole gives the command line its output. The exe is a window program: when started from a
// console without redirection it has no stdout, so it writes to the parent's console (output that
// goes to a pipe or a file needs nothing).
func useConsole() {
	if _, err := os.Stdout.Stat(); err == nil {
		return
	}
	attach := syscall.NewLazyDLL("kernel32.dll").NewProc("AttachConsole")
	const parent = ^uintptr(0) // ATTACH_PARENT_PROCESS
	if r, _, _ := attach.Call(parent); r == 0 {
		return
	}
	if f, err := os.OpenFile("CONOUT$", os.O_WRONLY, 0); err == nil {
		os.Stdout, os.Stderr = f, f
	}
}
