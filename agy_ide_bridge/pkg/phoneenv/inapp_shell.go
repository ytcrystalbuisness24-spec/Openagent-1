package phoneenv

import (
	"archive/zip"
	"bufio"
	"bytes"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"runtime"
	"sort"
	"strings"
	"time"
)

// RunInAppShell provides a built-in, Play-Store-compliant interactive workspace shell inside
// libagy_bridge.so so mobile users on Android 7-16+ (targetSdk 36) have immediate file,
// GitHub archive clone, and Openagent CLI inspection commands without external binary downloads.
func RunInAppShell(args []string) int {
	home := strings.TrimSpace(os.Getenv("HOME"))
	if home == "" {
		if wd, err := os.Getwd(); err == nil {
			home = wd
		} else {
			home = "."
		}
	}
	_ = os.MkdirAll(home, 0o755)
	_ = os.MkdirAll(filepath.Join(home, "projects"), 0o755)

	if wd, err := os.Getwd(); err != nil || wd == "/" {
		_ = os.Chdir(filepath.Join(home, "projects"))
	}

	if len(args) >= 2 && args[0] == "-c" {
		return execShellLine(strings.Join(args[1:], " "), home, os.Stdout, os.Stderr)
	}

	fmt.Fprintln(os.Stdout, "Openagent In-App Workspace Shell (v1.0.0) — Play & Direct Sandbox")
	fmt.Fprintln(os.Stdout, "Type 'help' for built-in commands (ls, cd, mkdir, cat, git clone, opengravity, openx, opencode, openforge, openseek).")

	reader := bufio.NewReader(os.Stdin)
	for {
		cwd, _ := os.Getwd()
		displayDir := cwd
		if strings.HasPrefix(cwd, home) {
			rel := strings.TrimPrefix(cwd, home)
			if rel == "" {
				displayDir = "~"
			} else {
				displayDir = "~" + rel
			}
		}
		fmt.Fprintf(os.Stdout, "openagent:%s $ ", displayDir)
		line, err := reader.ReadString('\n')
		if err != nil && len(strings.TrimSpace(line)) == 0 {
			if errors.Is(err, io.EOF) {
				fmt.Fprintln(os.Stdout)
				return 0
			}
			return 1
		}
		trimmed := strings.TrimSpace(line)
		if trimmed == "exit" || trimmed == "quit" {
			return 0
		}
		_ = execShellLine(trimmed, home, os.Stdout, os.Stderr)
		if errors.Is(err, io.EOF) {
			return 0
		}
	}
}

func execShellLine(line, home string, stdout, stderr io.Writer) int {
	tokens := splitShellTokens(line)
	if len(tokens) == 0 {
		return 0
	}
	cmd := tokens[0]
	args := tokens[1:]

	switch cmd {
	case "help":
		fmt.Fprintln(stdout, "Built-in Openagent commands:")
		fmt.Fprintln(stdout, "  Navigation : pwd, cd <dir>, ls [dir], ll [dir], find [dir]")
		fmt.Fprintln(stdout, "  Files      : mkdir [-p] <dir>, touch <file>, cat <file>, head [-n] <file>, cp <src> <dst>, mv <src> <dst>, rm [-rf] <path>, grep <pat> <file>")
		fmt.Fprintln(stdout, "  Workspaces : openagent, opengravity, openx, opencode, openforge, openseek, termux-info")
		fmt.Fprintln(stdout, "  GitHub     : git clone <owner/repo | https://github.com/owner/repo> [dest]")
		fmt.Fprintln(stdout, "  System     : echo, env, uname, whoami, which <cmd>, clear, exit")
		return 0
	case "pwd":
		cwd, _ := os.Getwd()
		fmt.Fprintln(stdout, cwd)
		return 0
	case "cd":
		target := home
		if len(args) > 0 && args[0] != "" {
			target = expandShellPath(args[0], home)
		}
		if err := os.Chdir(target); err != nil {
			fmt.Fprintf(stderr, "cd: %v\n", err)
			return 1
		}
		return 0
	case "ls", "ll":
		longMode := cmd == "ll"
		dir := "."
		for _, a := range args {
			if a == "-l" || a == "-la" || a == "-al" {
				longMode = true
			} else if !strings.HasPrefix(a, "-") {
				dir = expandShellPath(a, home)
			}
		}
		entries, err := os.ReadDir(dir)
		if err != nil {
			fmt.Fprintf(stderr, "%s: %v\n", cmd, err)
			return 1
		}
		sort.Slice(entries, func(i, j int) bool { return entries[i].Name() < entries[j].Name() })
		for _, e := range entries {
			if longMode {
				info, _ := e.Info()
				size := int64(0)
				mode := "-rw-r--r--"
				if info != nil {
					size = info.Size()
					mode = info.Mode().String()
				}
				suffix := ""
				if e.IsDir() {
					suffix = "/"
				}
				fmt.Fprintf(stdout, "%s %8d %s%s\n", mode, size, e.Name(), suffix)
			} else {
				if e.IsDir() {
					fmt.Fprintf(stdout, "%s/  ", e.Name())
				} else {
					fmt.Fprintf(stdout, "%s  ", e.Name())
				}
			}
		}
		if !longMode && len(entries) > 0 {
			fmt.Fprintln(stdout)
		}
		return 0
	case "mkdir":
		for _, a := range args {
			if strings.HasPrefix(a, "-") {
				continue
			}
			if err := os.MkdirAll(expandShellPath(a, home), 0o755); err != nil {
				fmt.Fprintf(stderr, "mkdir: %v\n", err)
				return 1
			}
		}
		return 0
	case "touch":
		for _, a := range args {
			p := expandShellPath(a, home)
			f, err := os.OpenFile(p, os.O_CREATE|os.O_WRONLY, 0o644)
			if err != nil {
				fmt.Fprintf(stderr, "touch: %v\n", err)
				return 1
			}
			_ = f.Close()
		}
		return 0
	case "cat":
		if len(args) == 0 {
			return 0
		}
		for _, a := range args {
			b, err := os.ReadFile(expandShellPath(a, home))
			if err != nil {
				fmt.Fprintf(stderr, "cat: %v\n", err)
				return 1
			}
			_, _ = stdout.Write(b)
			if len(b) > 0 && b[len(b)-1] != '\n' {
				fmt.Fprintln(stdout)
			}
		}
		return 0
	case "head":
		if len(args) == 0 {
			return 1
		}
		file := expandShellPath(args[len(args)-1], home)
		b, err := os.ReadFile(file)
		if err != nil {
			fmt.Fprintf(stderr, "head: %v\n", err)
			return 1
		}
		lines := strings.Split(string(b), "\n")
		limit := 15
		if len(lines) < limit {
			limit = len(lines)
		}
		for _, l := range lines[:limit] {
			fmt.Fprintln(stdout, l)
		}
		return 0
	case "grep":
		if len(args) < 2 {
			fmt.Fprintln(stderr, "usage: grep <pattern> <file>")
			return 1
		}
		pat := args[0]
		b, err := os.ReadFile(expandShellPath(args[1], home))
		if err != nil {
			fmt.Fprintf(stderr, "grep: %v\n", err)
			return 1
		}
		for i, l := range strings.Split(string(b), "\n") {
			if strings.Contains(l, pat) {
				fmt.Fprintf(stdout, "%d: %s\n", i+1, l)
			}
		}
		return 0
	case "find":
		root := "."
		if len(args) > 0 {
			root = expandShellPath(args[0], home)
		}
		_ = filepath.WalkDir(root, func(p string, d os.DirEntry, err error) error {
			if err == nil {
				fmt.Fprintln(stdout, p)
			}
			return nil
		})
		return 0
	case "cp":
		if len(args) < 2 {
			fmt.Fprintln(stderr, "usage: cp <src> <dst>")
			return 1
		}
		src := expandShellPath(args[0], home)
		dst := expandShellPath(args[1], home)
		b, err := os.ReadFile(src)
		if err != nil {
			fmt.Fprintf(stderr, "cp: %v\n", err)
			return 1
		}
		if err := os.WriteFile(dst, b, 0o644); err != nil {
			fmt.Fprintf(stderr, "cp: %v\n", err)
			return 1
		}
		return 0
	case "mv":
		if len(args) < 2 {
			fmt.Fprintln(stderr, "usage: mv <src> <dst>")
			return 1
		}
		if err := os.Rename(expandShellPath(args[0], home), expandShellPath(args[1], home)); err != nil {
			fmt.Fprintf(stderr, "mv: %v\n", err)
			return 1
		}
		return 0
	case "rm":
		recursive := false
		var targets []string
		for _, a := range args {
			if strings.HasPrefix(a, "-") {
				if strings.ContainsAny(a, "rR") {
					recursive = true
				}
			} else {
				targets = append(targets, expandShellPath(a, home))
			}
		}
		for _, t := range targets {
			var err error
			if recursive {
				err = os.RemoveAll(t)
			} else {
				err = os.Remove(t)
			}
			if err != nil {
				fmt.Fprintf(stderr, "rm: %v\n", err)
				return 1
			}
		}
		return 0
	case "echo":
		fmt.Fprintln(stdout, strings.Join(args, " "))
		return 0
	case "env":
		environ := os.Environ()
		sort.Strings(environ)
		for _, kv := range environ {
			key, _, _ := strings.Cut(kv, "=")
			upper := strings.ToUpper(key)
			if strings.Contains(upper, "KEY") || strings.Contains(upper, "TOKEN") || strings.Contains(upper, "SECRET") {
				fmt.Fprintf(stdout, "%s=***\n", key)
			} else {
				fmt.Fprintln(stdout, kv)
			}
		}
		return 0
	case "uname":
		fmt.Fprintf(stdout, "Linux openagent %s %s Android\n", runtime.GOOS, runtime.GOARCH)
		return 0
	case "whoami":
		fmt.Fprintln(stdout, "openagent")
		return 0
	case "which":
		if len(args) == 0 {
			return 1
		}
		fmt.Fprintf(stdout, "%s (Openagent in-app shell built-in)\n", args[0])
		return 0
	case "clear":
		fmt.Fprint(stdout, "\033[H\033[2J")
		return 0
	case "termux-info", "openagent":
		cwd, _ := os.Getwd()
		fmt.Fprintf(stdout, "Openagent v1.0.0 Workspace (%s/%s)\nHome: %s\nCWD: %s\nWorkspaces: Opengravity, OpenX, OpenCode, OpenForge, OpenSeek\n",
			runtime.GOOS, runtime.GOARCH, home, cwd)
		return 0
	case "opengravity", "openx", "opencode", "openforge", "openseek":
		fmt.Fprintf(stdout, "[%s] Use the main Openagent Chat tab, Settings -> Account, or Custom API Providers to chat with %s.\n", cmd, cmd)
		return 0
	case "git":
		if len(args) >= 2 && args[0] == "clone" {
			dest := ""
			if len(args) >= 3 {
				dest = expandShellPath(args[2], home)
			}
			out, err := cloneGitHubZip(args[1], dest, home)
			if err != nil {
				fmt.Fprintf(stderr, "git clone: %v\n", err)
				return 1
			}
			fmt.Fprintf(stdout, "Cloned repository archive into %s\n", out)
			return 0
		}
		fmt.Fprintln(stdout, "Openagent sandbox git: supported subcommand 'git clone <owner/repo|https://github.com/owner/repo> [dir]'")
		return 0
	default:
		fmt.Fprintf(stderr, "%s: not available in sandbox shell (type 'help' for built-in commands or use Direct APK / Connect to PC / SSH for apt tools)\n", cmd)
		return 127
	}
}

func cloneGitHubZip(raw, destDir, home string) (string, error) {
	clean := strings.TrimSpace(raw)
	clean = strings.TrimSuffix(clean, "/")
	clean = strings.TrimSuffix(clean, ".git")
	clean = strings.TrimPrefix(clean, "https://github.com/")
	clean = strings.TrimPrefix(clean, "http://github.com/")
	clean = strings.TrimPrefix(clean, "github.com/")
	parts := strings.Split(clean, "/")
	if len(parts) < 2 || parts[0] == "" || parts[1] == "" {
		return "", fmt.Errorf("expected owner/repo or GitHub URL, got %q", raw)
	}
	slug := parts[0] + "/" + parts[1]
	target := destDir
	if target == "" {
		target = filepath.Join(home, "projects", parts[1])
	}
	if err := os.MkdirAll(target, 0o755); err != nil {
		return "", err
	}

	client := &http.Client{Timeout: 60 * time.Second}
	resp, err := client.Get("https://codeload.github.com/" + slug + "/zip/HEAD")
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", fmt.Errorf("HTTP %d fetching %s", resp.StatusCode, slug)
	}
	body, err := io.ReadAll(io.LimitReader(resp.Body, 128<<20))
	if err != nil {
		return "", err
	}
	zr, err := zip.NewReader(bytes.NewReader(body), int64(len(body)))
	if err != nil {
		return "", err
	}
	cleanTarget := filepath.Clean(target)
	for _, f := range zr.File {
		_, rel, ok := strings.Cut(f.Name, "/")
		if !ok || rel == "" {
			continue
		}
		outPath := filepath.Clean(filepath.Join(cleanTarget, rel))
		if !strings.HasPrefix(outPath, cleanTarget+string(os.PathSeparator)) && outPath != cleanTarget {
			return "", fmt.Errorf("unsafe zip path: %s", f.Name)
		}
		if f.FileInfo().IsDir() {
			_ = os.MkdirAll(outPath, 0o755)
			continue
		}
		if err := os.MkdirAll(filepath.Dir(outPath), 0o755); err != nil {
			return "", err
		}
		rc, err := f.Open()
		if err != nil {
			return "", err
		}
		wf, err := os.OpenFile(outPath, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o644)
		if err != nil {
			_ = rc.Close()
			return "", err
		}
		_, copyErr := io.Copy(wf, rc)
		_ = wf.Close()
		_ = rc.Close()
		if copyErr != nil {
			return "", copyErr
		}
	}
	return cleanTarget, nil
}

func expandShellPath(p, home string) string {
	if p == "~" {
		return home
	}
	if strings.HasPrefix(p, "~/") {
		return filepath.Join(home, strings.TrimPrefix(p, "~/"))
	}
	return p
}

func splitShellTokens(s string) []string {
	var out []string
	var cur strings.Builder
	var quote rune
	for _, r := range s {
		switch {
		case quote != 0:
			if r == quote {
				quote = 0
			} else {
				cur.WriteRune(r)
			}
		case r == '\'' || r == '"':
			quote = r
		case r == ' ' || r == '\t':
			if cur.Len() > 0 {
				out = append(out, cur.String())
				cur.Reset()
			}
		default:
			cur.WriteRune(r)
		}
	}
	if cur.Len() > 0 {
		out = append(out, cur.String())
	}
	return out
}
