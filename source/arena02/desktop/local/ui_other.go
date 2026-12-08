//go:build !windows

package main

import (
	"os/exec"
	"runtime"
	"strings"
)

func hideWindow(*exec.Cmd) {}

// alert shows a dialog on macOS (the app has no terminal window); elsewhere the log is enough.
func alert(title, text string) {
	if runtime.GOOS != "darwin" {
		return
	}
	q := func(s string) string { return `"` + strings.NewReplacer(`\`, `\\`, `"`, `\"`).Replace(s) + `"` }
	exec.Command("osascript", "-e", "display dialog "+q(text)+" with title "+q(title)+` buttons {"OK"} default button "OK" with icon caution`).Run()
}
