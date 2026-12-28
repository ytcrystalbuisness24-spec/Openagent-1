package phoneenv

import (
	"archive/tar"
	"archive/zip"
	"bufio"
	"bytes"
	"compress/gzip"
	"crypto/md5"
	"crypto/sha1"
	"crypto/sha256"
	"encoding/base64"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"runtime"
	"sort"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// RunInAppShell provides a built-in, Play-Store-compliant interactive Termux/Linux workspace
// shell inside libagy_bridge.so so mobile users on Android 7-16+ (targetSdk 36) have POSIX
// file tools, archives, pipes, checksums, curl/wget, GitHub sync, and Openagent CLI access
// without external binary downloads.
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
	_ = os.MkdirAll(filepath.Join(home, ".shortcuts"), 0o755)

	if wd, err := os.Getwd(); err != nil || wd == "/" {
		_ = os.Chdir(filepath.Join(home, "projects"))
	}

	if len(args) >= 2 && args[0] == "-c" {
		return execShellLine(strings.Join(args[1:], " "), home, os.Stdout, os.Stderr)
	}

	fmt.Fprintln(os.Stdout, "Openagent In-App Termux/Linux Workspace Shell (v1.0.0)")
	fmt.Fprintln(os.Stdout, "Type 'help' for built-in Linux tools (pipes |, tar, gzip, zip, grep, sed-style cut/tr, sha256sum, curl, git clone, Opengravity/OpenX/OpenCode/OpenForge/OpenSeek).")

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

type shellOp int

const (
	opSeq shellOp = iota
	opAnd
	opOr
)

type shellStatement struct {
	text string
	op   shellOp
}

func execShellLine(line, home string, stdout, stderr io.Writer) int {
	statements := splitShellStatements(line)
	lastCode := 0
	for _, stmt := range statements {
		cmdLine := strings.TrimSpace(stmt.text)
		if cmdLine == "" {
			continue
		}
		if stmt.op == opAnd && lastCode != 0 {
			continue
		}
		if stmt.op == opOr && lastCode == 0 {
			continue
		}
		lastCode = execPipeline(cmdLine, home, stdout, stderr)
	}
	return lastCode
}

func splitShellStatements(line string) []shellStatement {
	var out []shellStatement
	var cur strings.Builder
	var quote rune
	nextOp := opSeq
	runes := []rune(line)
	for i := 0; i < len(runes); i++ {
		r := runes[i]
		if quote != 0 {
			if r == quote {
				quote = 0
			}
			cur.WriteRune(r)
			continue
		}
		if r == '\'' || r == '"' {
			quote = r
			cur.WriteRune(r)
			continue
		}
		if r == ';' {
			out = append(out, shellStatement{text: cur.String(), op: nextOp})
			cur.Reset()
			nextOp = opSeq
			continue
		}
		if r == '&' && i+1 < len(runes) && runes[i+1] == '&' {
			out = append(out, shellStatement{text: cur.String(), op: nextOp})
			cur.Reset()
			nextOp = opAnd
			i++
			continue
		}
		if r == '|' && i+1 < len(runes) && runes[i+1] == '|' {
			out = append(out, shellStatement{text: cur.String(), op: nextOp})
			cur.Reset()
			nextOp = opOr
			i++
			continue
		}
		cur.WriteRune(r)
	}
	if strings.TrimSpace(cur.String()) != "" {
		out = append(out, shellStatement{text: cur.String(), op: nextOp})
	}
	return out
}

func splitPipeStages(line string) []string {
	var out []string
	var cur strings.Builder
	var quote rune
	for _, r := range line {
		if quote != 0 {
			if r == quote {
				quote = 0
			}
			cur.WriteRune(r)
			continue
		}
		if r == '\'' || r == '"' {
			quote = r
			cur.WriteRune(r)
			continue
		}
		if r == '|' {
			out = append(out, strings.TrimSpace(cur.String()))
			cur.Reset()
			continue
		}
		cur.WriteRune(r)
	}
	if tail := strings.TrimSpace(cur.String()); tail != "" {
		out = append(out, tail)
	}
	return out
}

func execPipeline(line, home string, stdout, stderr io.Writer) int {
	stages := splitPipeStages(line)
	if len(stages) == 0 {
		return 0
	}
	var pipeData []byte
	lastCode := 0
	for idx, stage := range stages {
		var inReader io.Reader
		if idx > 0 {
			inReader = bytes.NewReader(pipeData)
		} else {
			inReader = strings.NewReader("")
		}
		var stageOut bytes.Buffer
		var targetOut io.Writer
		if idx < len(stages)-1 {
			targetOut = &stageOut
		} else {
			targetOut = stdout
		}
		lastCode = execSingleCommand(stage, home, inReader, targetOut, stderr)
		if idx < len(stages)-1 {
			pipeData = stageOut.Bytes()
		}
	}
	return lastCode
}

func execSingleCommand(line, home string, stdin io.Reader, stdout, stderr io.Writer) int {
	tokens := splitShellTokens(line, true)
	if len(tokens) == 0 {
		return 0
	}

	var redirectPath string
	var redirectAppend bool
	var cleaned []string
	for i := 0; i < len(tokens); i++ {
		if (tokens[i] == ">" || tokens[i] == ">>") && i+1 < len(tokens) {
			redirectAppend = tokens[i] == ">>"
			redirectPath = expandShellPath(tokens[i+1], home)
			i++
			continue
		}
		cleaned = append(cleaned, tokens[i])
	}
	if len(cleaned) == 0 {
		return 0
	}

	// Support inline KEY=VAL assignments (single assignment without command)
	if len(cleaned) == 1 && strings.Contains(cleaned[0], "=") && !strings.HasPrefix(cleaned[0], "=") {
		k, v, _ := strings.Cut(cleaned[0], "=")
		if isEnvIdent(k) {
			_ = os.Setenv(k, v)
			return 0
		}
	}

	var redirectBuf bytes.Buffer
	outWriter := stdout
	if redirectPath != "" {
		outWriter = &redirectBuf
	}

	cmd := cleaned[0]
	args := cleaned[1:]
	code := runBuiltinCommand(cmd, args, home, stdin, outWriter, stderr)

	if redirectPath != "" {
		if mkErr := os.MkdirAll(filepath.Dir(redirectPath), 0o755); mkErr != nil {
			fmt.Fprintf(stderr, "redirect: %v\n", mkErr)
			return 1
		}
		flags := os.O_CREATE | os.O_WRONLY
		if redirectAppend {
			flags |= os.O_APPEND
		} else {
			flags |= os.O_TRUNC
		}
		f, err := os.OpenFile(redirectPath, flags, 0o644)
		if err != nil {
			fmt.Fprintf(stderr, "redirect: %v\n", err)
			return 1
		}
		_, writeErr := f.Write(redirectBuf.Bytes())
		_ = f.Close()
		if writeErr != nil {
			fmt.Fprintf(stderr, "redirect: %v\n", writeErr)
			return 1
		}
	}
	return code
}

func runBuiltinCommand(cmd string, args []string, home string, stdin io.Reader, stdout, stderr io.Writer) int {
	switch cmd {
	case "sh", "bash":
		for i, a := range args {
			if a == "-c" && i+1 < len(args) {
				return execShellLine(strings.Join(args[i+1:], " "), home, stdout, stderr)
			}
		}
		fmt.Fprintln(stdout, "Openagent sandbox shell (sh/bash built-in). Pass '-c <command>' or type built-in commands.")
		return 0
	case "help":
		fmt.Fprintln(stdout, "Built-in Openagent Termux/Linux commands:")
		fmt.Fprintln(stdout, "  Shell      : | pipes, && || ; chaining, > >> redirection, export, unset, env, printenv")
		fmt.Fprintln(stdout, "  Navigation : pwd, cd <dir>, ls [-la] [dir], ll [dir], tree [dir], find [dir], realpath, du, df, stat")
		fmt.Fprintln(stdout, "  Files/Text : mkdir, touch, cat, head, tail, wc, grep [-ivnc], sort [-r], uniq, cut, tr, diff, tee, cp, mv, rm, ln, chmod")
		fmt.Fprintln(stdout, "  Archives   : tar [-czf|-xzf|-tf], gzip, gunzip, zip, unzip, base64 [-d], sha256sum, sha1sum, md5sum")
		fmt.Fprintln(stdout, "  Network    : curl <url>, wget <url>, nc -z <host> <port>")
		fmt.Fprintln(stdout, "  Termux     : termux-info, termux-setup-storage, openagent, opengravity, openx, opencode, openforge, openseek, git clone/pull/status")
		fmt.Fprintln(stdout, "  System     : ps, free, uptime, date, id, hostname, uname, whoami, basename, dirname, which, sleep, true, false, clear, exit")
		return 0
	case "export":
		if len(args) == 0 {
			return runBuiltinCommand("env", nil, home, stdin, stdout, stderr)
		}
		for _, a := range args {
			if k, v, ok := strings.Cut(a, "="); ok && isEnvIdent(k) {
				_ = os.Setenv(k, v)
			}
		}
		return 0
	case "unset":
		for _, a := range args {
			_ = os.Unsetenv(a)
		}
		return 0
	case "pwd":
		cwd, _ := os.Getwd()
		fmt.Fprintln(stdout, cwd)
		return 0
	case "realpath":
		if len(args) == 0 {
			cwd, _ := os.Getwd()
			fmt.Fprintln(stdout, cwd)
			return 0
		}
		abs, err := filepath.Abs(expandShellPath(args[0], home))
		if err != nil {
			fmt.Fprintf(stderr, "realpath: %v\n", err)
			return 1
		}
		fmt.Fprintln(stdout, abs)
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
		_ = os.Setenv("OLDPWD", os.Getenv("PWD"))
		if cwd, err := os.Getwd(); err == nil {
			_ = os.Setenv("PWD", cwd)
		}
		return 0
	case "ls", "ll":
		longMode := cmd == "ll"
		showAll := false
		dir := "."
		for _, a := range args {
			if strings.HasPrefix(a, "-") {
				if strings.Contains(a, "l") {
					longMode = true
				}
				if strings.Contains(a, "a") {
					showAll = true
				}
			} else {
				dir = expandShellPath(a, home)
			}
		}
		entries, err := os.ReadDir(dir)
		if err != nil {
			fmt.Fprintf(stderr, "%s: %v\n", cmd, err)
			return 1
		}
		sort.Slice(entries, func(i, j int) bool { return entries[i].Name() < entries[j].Name() })
		shown := 0
		for _, e := range entries {
			if !showAll && strings.HasPrefix(e.Name(), ".") {
				continue
			}
			shown++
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
		if !longMode && shown > 0 {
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
			_, _ = io.Copy(stdout, stdin)
			return 0
		}
		for _, a := range args {
			if a == "-" {
				_, _ = io.Copy(stdout, stdin)
				continue
			}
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
	case "tee":
		appendMode := false
		var files []string
		for _, a := range args {
			if a == "-a" {
				appendMode = true
			} else if !strings.HasPrefix(a, "-") {
				files = append(files, expandShellPath(a, home))
			}
		}
		data, _ := io.ReadAll(stdin)
		_, _ = stdout.Write(data)
		flags := os.O_CREATE | os.O_WRONLY
		if appendMode {
			flags |= os.O_APPEND
		} else {
			flags |= os.O_TRUNC
		}
		for _, fpath := range files {
			f, err := os.OpenFile(fpath, flags, 0o644)
			if err == nil {
				_, _ = f.Write(data)
				_ = f.Close()
			}
		}
		return 0
	case "head", "tail":
		limit := 15
		fileArg := ""
		for i := 0; i < len(args); i++ {
			if args[i] == "-n" && i+1 < len(args) {
				if n, err := strconv.Atoi(args[i+1]); err == nil && n > 0 {
					limit = n
				}
				i++
			} else if strings.HasPrefix(args[i], "-") && len(args[i]) > 1 {
				if n, err := strconv.Atoi(args[i][1:]); err == nil && n > 0 {
					limit = n
				}
			} else {
				fileArg = args[i]
			}
		}
		b, err := readInputOrFile(fileArg, home, stdin)
		if err != nil {
			fmt.Fprintf(stderr, "%s: %v\n", cmd, err)
			return 1
		}
		lines := splitLinesClean(b)
		if cmd == "head" {
			if len(lines) < limit {
				limit = len(lines)
			}
			for _, l := range lines[:limit] {
				fmt.Fprintln(stdout, l)
			}
		} else {
			start := len(lines) - limit
			if start < 0 {
				start = 0
			}
			for _, l := range lines[start:] {
				fmt.Fprintln(stdout, l)
			}
		}
		return 0
	case "wc":
		linesOnly, wordsOnly, bytesOnly := false, false, false
		target := ""
		for _, a := range args {
			switch a {
			case "-l":
				linesOnly = true
			case "-w":
				wordsOnly = true
			case "-c":
				bytesOnly = true
			default:
				if !strings.HasPrefix(a, "-") {
					target = a
				}
			}
		}
		b, err := readInputOrFile(target, home, stdin)
		if err != nil {
			fmt.Fprintf(stderr, "wc: %v\n", err)
			return 1
		}
		lineCount := strings.Count(string(b), "\n")
		wordCount := len(strings.Fields(string(b)))
		byteCount := len(b)
		switch {
		case linesOnly:
			fmt.Fprintf(stdout, "%d\n", lineCount)
		case wordsOnly:
			fmt.Fprintf(stdout, "%d\n", wordCount)
		case bytesOnly:
			fmt.Fprintf(stdout, "%d\n", byteCount)
		default:
			label := target
			if label != "" {
				label = " " + expandShellPath(target, home)
			}
			fmt.Fprintf(stdout, "%d %d %d%s\n", lineCount, wordCount, byteCount, label)
		}
		return 0
	case "sort", "uniq":
		reverse := false
		countUniq := false
		target := ""
		for _, a := range args {
			if a == "-r" {
				reverse = true
			} else if a == "-c" {
				countUniq = true
			} else if !strings.HasPrefix(a, "-") {
				target = a
			}
		}
		b, err := readInputOrFile(target, home, stdin)
		if err != nil {
			fmt.Fprintf(stderr, "%s: %v\n", cmd, err)
			return 1
		}
		lines := splitLinesClean(b)
		if cmd == "sort" {
			sort.Strings(lines)
			if reverse {
				for i, j := 0, len(lines)-1; i < j; i, j = i+1, j-1 {
					lines[i], lines[j] = lines[j], lines[i]
				}
			}
			for _, l := range lines {
				fmt.Fprintln(stdout, l)
			}
		} else {
			for i := 0; i < len(lines); {
				j := i + 1
				for j < len(lines) && lines[j] == lines[i] {
					j++
				}
				if countUniq {
					fmt.Fprintf(stdout, "%4d %s\n", j-i, lines[i])
				} else {
					fmt.Fprintln(stdout, lines[i])
				}
				i = j
			}
		}
		return 0
	case "cut":
		delim := "\t"
		fieldSpec := "1"
		target := ""
		for i := 0; i < len(args); i++ {
			a := args[i]
			switch {
			case a == "-d" && i+1 < len(args):
				delim = args[i+1]
				i++
			case strings.HasPrefix(a, "-d") && len(a) > 2:
				delim = a[2:]
			case a == "-f" && i+1 < len(args):
				fieldSpec = args[i+1]
				i++
			case strings.HasPrefix(a, "-f") && len(a) > 2:
				fieldSpec = a[2:]
			case !strings.HasPrefix(a, "-"):
				target = a
			}
		}
		b, err := readInputOrFile(target, home, stdin)
		if err != nil {
			fmt.Fprintf(stderr, "cut: %v\n", err)
			return 1
		}
		idx, _ := strconv.Atoi(strings.Split(fieldSpec, ",")[0])
		if idx < 1 {
			idx = 1
		}
		for _, l := range splitLinesClean(b) {
			parts := strings.Split(l, delim)
			if idx-1 < len(parts) {
				fmt.Fprintln(stdout, parts[idx-1])
			} else {
				fmt.Fprintln(stdout)
			}
		}
		return 0
	case "tr":
		deleteMode := false
		var sets []string
		for _, a := range args {
			if a == "-d" {
				deleteMode = true
			} else {
				sets = append(sets, a)
			}
		}
		b, _ := io.ReadAll(stdin)
		s := string(b)
		if deleteMode && len(sets) >= 1 {
			drop := sets[0]
			var out strings.Builder
			for _, r := range s {
				if !strings.ContainsRune(drop, r) {
					out.WriteRune(r)
				}
			}
			fmt.Fprint(stdout, out.String())
			return 0
		}
		if len(sets) >= 2 {
			fromRunes := []rune(expandTrRange(sets[0]))
			toRunes := []rune(expandTrRange(sets[1]))
			if len(toRunes) == 0 {
				return 1
			}
			var out strings.Builder
			for _, r := range s {
				replaced := false
				for idx, fr := range fromRunes {
					if r == fr {
						if idx < len(toRunes) {
							out.WriteRune(toRunes[idx])
						} else {
							out.WriteRune(toRunes[len(toRunes)-1])
						}
						replaced = true
						break
					}
				}
				if !replaced {
					out.WriteRune(r)
				}
			}
			fmt.Fprint(stdout, out.String())
			return 0
		}
		fmt.Fprint(stdout, s)
		return 0
	case "diff":
		if len(args) < 2 {
			fmt.Fprintln(stderr, "usage: diff <file1> <file2>")
			return 1
		}
		b1, err1 := os.ReadFile(expandShellPath(args[0], home))
		b2, err2 := os.ReadFile(expandShellPath(args[1], home))
		if err1 != nil || err2 != nil {
			fmt.Fprintf(stderr, "diff: %v %v\n", err1, err2)
			return 2
		}
		l1 := splitLinesClean(b1)
		l2 := splitLinesClean(b2)
		maxLen := len(l1)
		if len(l2) > maxLen {
			maxLen = len(l2)
		}
		changed := false
		for i := 0; i < maxLen; i++ {
			var a, bLine string
			hasA, hasB := i < len(l1), i < len(l2)
			if hasA {
				a = l1[i]
			}
			if hasB {
				bLine = l2[i]
			}
			if !hasA || !hasB || a != bLine {
				changed = true
				if hasA {
					fmt.Fprintf(stdout, "-%d: %s\n", i+1, a)
				}
				if hasB {
					fmt.Fprintf(stdout, "+%d: %s\n", i+1, bLine)
				}
			}
		}
		if changed {
			return 1
		}
		return 0
	case "grep":
		ignoreCase, showLineNum, invert, countOnly := false, false, false, false
		var pos []string
		for _, a := range args {
			if strings.HasPrefix(a, "-") && len(a) > 1 {
				if strings.Contains(a, "i") {
					ignoreCase = true
				}
				if strings.Contains(a, "n") {
					showLineNum = true
				}
				if strings.Contains(a, "v") {
					invert = true
				}
				if strings.Contains(a, "c") {
					countOnly = true
				}
			} else {
				pos = append(pos, a)
			}
		}
		if len(pos) == 0 {
			fmt.Fprintln(stderr, "usage: grep [-ivnc] <pattern> [file]")
			return 1
		}
		pat := pos[0]
		target := ""
		if len(pos) >= 2 {
			target = pos[1]
		}
		b, err := readInputOrFile(target, home, stdin)
		if err != nil {
			fmt.Fprintf(stderr, "grep: %v\n", err)
			return 1
		}
		checkPat := pat
		if ignoreCase {
			checkPat = strings.ToLower(pat)
		}
		matches := 0
		for i, l := range splitLinesClean(b) {
			hay := l
			if ignoreCase {
				hay = strings.ToLower(l)
			}
			matched := strings.Contains(hay, checkPat)
			if invert {
				matched = !matched
			}
			if matched {
				matches++
				if !countOnly {
					if showLineNum {
						fmt.Fprintf(stdout, "%d:%s\n", i+1, l)
					} else {
						fmt.Fprintln(stdout, l)
					}
				}
			}
		}
		if countOnly {
			fmt.Fprintln(stdout, matches)
		}
		if matches == 0 {
			return 1
		}
		return 0
	case "base64":
		decode := false
		target := ""
		for _, a := range args {
			if a == "-d" || a == "--decode" {
				decode = true
			} else if !strings.HasPrefix(a, "-") {
				target = a
			}
		}
		b, err := readInputOrFile(target, home, stdin)
		if err != nil {
			fmt.Fprintf(stderr, "base64: %v\n", err)
			return 1
		}
		if decode {
			dec, dErr := base64.StdEncoding.DecodeString(strings.TrimSpace(string(b)))
			if dErr != nil {
				fmt.Fprintf(stderr, "base64: %v\n", dErr)
				return 1
			}
			_, _ = stdout.Write(dec)
		} else {
			fmt.Fprintln(stdout, base64.StdEncoding.EncodeToString(b))
		}
		return 0
	case "sha256sum", "sha1sum", "md5sum":
		if len(args) == 0 {
			b, _ := io.ReadAll(stdin)
			fmt.Fprintf(stdout, "%s  -\n", computeDigest(cmd, b))
			return 0
		}
		for _, a := range args {
			b, err := os.ReadFile(expandShellPath(a, home))
			if err != nil {
				fmt.Fprintf(stderr, "%s: %v\n", cmd, err)
				return 1
			}
			fmt.Fprintf(stdout, "%s  %s\n", computeDigest(cmd, b), a)
		}
		return 0
	case "gzip", "gunzip":
		if len(args) == 0 {
			fmt.Fprintf(stderr, "usage: %s <file>\n", cmd)
			return 1
		}
		file := expandShellPath(args[len(args)-1], home)
		if cmd == "gzip" {
			data, err := os.ReadFile(file)
			if err != nil {
				fmt.Fprintf(stderr, "gzip: %v\n", err)
				return 1
			}
			outF, err := os.OpenFile(file+".gz", os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o644)
			if err != nil {
				fmt.Fprintf(stderr, "gzip: %v\n", err)
				return 1
			}
			gw := gzip.NewWriter(outF)
			_, _ = gw.Write(data)
			_ = gw.Close()
			_ = outF.Close()
			_ = os.Remove(file)
			return 0
		}
		inF, err := os.Open(file)
		if err != nil {
			fmt.Fprintf(stderr, "gunzip: %v\n", err)
			return 1
		}
		gr, err := gzip.NewReader(inF)
		if err != nil {
			_ = inF.Close()
			fmt.Fprintf(stderr, "gunzip: %v\n", err)
			return 1
		}
		raw, rErr := io.ReadAll(gr)
		_ = gr.Close()
		_ = inF.Close()
		if rErr != nil {
			fmt.Fprintf(stderr, "gunzip: %v\n", rErr)
			return 1
		}
		outPath := strings.TrimSuffix(file, ".gz")
		if outPath == file {
			outPath = file + ".out"
		}
		if err := os.WriteFile(outPath, raw, 0o644); err != nil {
			fmt.Fprintf(stderr, "gunzip: %v\n", err)
			return 1
		}
		_ = os.Remove(file)
		return 0
	case "tar":
		return runTarBuiltin(args, home, stdout, stderr)
	case "zip", "unzip":
		return runZipBuiltin(cmd, args, home, stdout, stderr)
	case "tree":
		root := "."
		if len(args) > 0 {
			root = expandShellPath(args[0], home)
		}
		count := 0
		_ = filepath.WalkDir(root, func(p string, d os.DirEntry, err error) error {
			if err != nil || count > 200 {
				return nil
			}
			rel, _ := filepath.Rel(root, p)
			if rel == "." {
				fmt.Fprintln(stdout, root)
				return nil
			}
			depth := strings.Count(rel, string(os.PathSeparator))
			indent := strings.Repeat("  ", depth)
			name := d.Name()
			if d.IsDir() {
				name += "/"
			}
			fmt.Fprintf(stdout, "%s├── %s\n", indent, name)
			count++
			return nil
		})
		return 0
	case "stat":
		if len(args) == 0 {
			return 1
		}
		p := expandShellPath(args[0], home)
		info, err := os.Stat(p)
		if err != nil {
			fmt.Fprintf(stderr, "stat: %v\n", err)
			return 1
		}
		fmt.Fprintf(stdout, "File: %s\nSize: %d\nMode: %s\nModified: %s\n",
			p, info.Size(), info.Mode().String(), info.ModTime().Format(time.RFC3339))
		return 0
	case "du":
		root := "."
		if len(args) > 0 && !strings.HasPrefix(args[len(args)-1], "-") {
			root = expandShellPath(args[len(args)-1], home)
		}
		var total int64
		_ = filepath.WalkDir(root, func(_ string, d os.DirEntry, err error) error {
			if err == nil && !d.IsDir() {
				if info, iErr := d.Info(); iErr == nil {
					total += info.Size()
				}
			}
			return nil
		})
		fmt.Fprintf(stdout, "%d KiB\t%s\n", (total+1023)/1024, root)
		return 0
	case "df":
		var st syscall.Statfs_t
		if err := syscall.Statfs(home, &st); err != nil {
			fmt.Fprintf(stderr, "df: %v\n", err)
			return 1
		}
		totalMB := (st.Blocks * uint64(st.Bsize)) / (1024 * 1024)
		availMB := (st.Bavail * uint64(st.Bsize)) / (1024 * 1024)
		fmt.Fprintf(stdout, "Filesystem      Size(MB)  Avail(MB) Mounted on\n")
		fmt.Fprintf(stdout, "openagent-fs    %8d  %9d %s\n", totalMB, availMB, home)
		return 0
	case "free":
		if b, err := os.ReadFile("/proc/meminfo"); err == nil {
			for _, l := range strings.Split(string(b), "\n") {
				if strings.HasPrefix(l, "MemTotal:") || strings.HasPrefix(l, "MemAvailable:") || strings.HasPrefix(l, "MemFree:") {
					fmt.Fprintln(stdout, l)
				}
			}
		} else {
			fmt.Fprintln(stdout, "Mem info unavailable in container")
		}
		return 0
	case "uptime":
		if b, err := os.ReadFile("/proc/uptime"); err == nil {
			secs := strings.Fields(string(b))
			if len(secs) > 0 {
				fmt.Fprintf(stdout, "up %s seconds\n", secs[0])
				return 0
			}
		}
		fmt.Fprintln(stdout, "up (openagent active)")
		return 0
	case "ps":
		entries, err := os.ReadDir("/proc")
		if err != nil {
			fmt.Fprintf(stdout, "%6d openagent-shell\n", os.Getpid())
			return 0
		}
		fmt.Fprintln(stdout, "   PID CMD")
		for _, e := range entries {
			if !e.IsDir() {
				continue
			}
			if _, nErr := strconv.Atoi(e.Name()); nErr != nil {
				continue
			}
			comm, cErr := os.ReadFile(filepath.Join("/proc", e.Name(), "comm"))
			if cErr == nil {
				fmt.Fprintf(stdout, "%6s %s\n", e.Name(), strings.TrimSpace(string(comm)))
			}
		}
		return 0
	case "sleep":
		if len(args) > 0 {
			if sec, err := strconv.ParseFloat(args[0], 64); err == nil && sec > 0 && sec <= 30 {
				time.Sleep(time.Duration(sec * float64(time.Second)))
			}
		}
		return 0
	case "chmod":
		if len(args) >= 2 {
			modeVal, err := strconv.ParseUint(args[0], 8, 32)
			if err == nil {
				for _, f := range args[1:] {
					_ = os.Chmod(expandShellPath(f, home), os.FileMode(modeVal))
				}
			}
		}
		return 0
	case "ln":
		var targets []string
		for _, a := range args {
			if !strings.HasPrefix(a, "-") {
				targets = append(targets, a)
			}
		}
		if len(targets) < 2 {
			return 1
		}
		if err := os.Symlink(expandShellPath(targets[0], home), expandShellPath(targets[1], home)); err != nil {
			fmt.Fprintf(stderr, "ln: %v\n", err)
			return 1
		}
		return 0
	case "basename":
		if len(args) == 0 {
			return 1
		}
		fmt.Fprintln(stdout, filepath.Base(args[0]))
		return 0
	case "dirname":
		if len(args) == 0 {
			return 1
		}
		fmt.Fprintln(stdout, filepath.Dir(args[0]))
		return 0
	case "date":
		fmt.Fprintln(stdout, time.Now().Format(time.RFC1123))
		return 0
	case "id":
		fmt.Fprintf(stdout, "uid=%d(openagent) gid=%d(openagent)\n", os.Getuid(), os.Getgid())
		return 0
	case "hostname":
		fmt.Fprintln(stdout, "openagent-android")
		return 0
	case "true":
		return 0
	case "false":
		return 1
	case "nc":
		if len(args) >= 3 && args[0] == "-z" {
			conn, err := net.DialTimeout("tcp", net.JoinHostPort(args[1], args[2]), 5*time.Second)
			if err != nil {
				fmt.Fprintf(stderr, "nc: connect failed: %v\n", err)
				return 1
			}
			_ = conn.Close()
			fmt.Fprintf(stdout, "Connection to %s %s port [tcp] succeeded!\n", args[1], args[2])
			return 0
		}
		fmt.Fprintln(stderr, "usage: nc -z <host> <port>")
		return 1
	case "curl", "wget":
		if len(args) == 0 {
			fmt.Fprintf(stderr, "usage: %s <url>\n", cmd)
			return 1
		}
		targetUrl := ""
		outFile := ""
		for i := 0; i < len(args); i++ {
			a := args[i]
			if (a == "-o" || a == "-O") && i+1 < len(args) {
				outFile = expandShellPath(args[i+1], home)
				i++
			} else if strings.HasPrefix(a, "http://") || strings.HasPrefix(a, "https://") {
				targetUrl = a
			}
		}
		if targetUrl == "" {
			fmt.Fprintf(stderr, "%s: provide http:// or https:// URL\n", cmd)
			return 1
		}
		client := &http.Client{Timeout: 30 * time.Second}
		resp, err := client.Get(targetUrl)
		if err != nil {
			fmt.Fprintf(stderr, "%s: %v\n", cmd, err)
			return 1
		}
		defer resp.Body.Close()
		body, err := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
		if err != nil {
			fmt.Fprintf(stderr, "%s: %v\n", cmd, err)
			return 1
		}
		if outFile != "" {
			if wErr := os.WriteFile(outFile, body, 0o644); wErr != nil {
				fmt.Fprintf(stderr, "%s: %v\n", cmd, wErr)
				return 1
			}
			fmt.Fprintf(stdout, "Saved %d bytes -> %s\n", len(body), outFile)
			return 0
		}
		_, _ = stdout.Write(body)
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
		src := expandShellPath(args[len(args)-2], home)
		dst := expandShellPath(args[len(args)-1], home)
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
	case "env", "printenv":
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
		fmt.Fprintf(stdout, "%s (Openagent in-app Termux/Linux built-in)\n", args[0])
		return 0
	case "clear":
		fmt.Fprint(stdout, "\033[H\033[2J")
		return 0
	case "termux-setup-storage":
		fmt.Fprintln(stdout, "Storage Access Framework (SAF) active. Workspace projects live under ~/projects and shared folders open securely via the Android Files picker.")
		return 0
	case "termux-info", "openagent":
		cwd, _ := os.Getwd()
		fmt.Fprintf(stdout, "Openagent v1.0.0 Termux/Linux Workspace (%s/%s)\nHome: %s\nCWD: %s\nWorkspaces: Opengravity, OpenX, OpenCode, OpenForge, OpenSeek\n",
			runtime.GOOS, runtime.GOARCH, home, cwd)
		return 0
	case "opengravity", "openx", "opencode", "openforge", "openseek", "claude", "codex", "agy", "dsh":
		fmt.Fprintf(stdout, "[%s] Active in Openagent Workspace. Open Chat or Settings -> Account / Custom API Keys to use %s with your own provider account or API key.\n", cmd, cmd)
		return 0
	case "python", "python3", "node", "npm", "pnpm", "pkg", "apt":
		fmt.Fprintf(stdout, "[%s] External unverified ELF package downloads are restricted on Android targetSdk 36 W^X sandbox. Use Built-in OpenTerm POSIX commands, Local Browser JS DevTools, Remote SSH, or Connect to PC for full %s toolchains.\n", cmd, cmd)
		return 0
	case "git":
		if len(args) >= 2 && (args[0] == "clone" || args[0] == "pull") {
			dest := ""
			if len(args) >= 3 {
				dest = expandShellPath(args[2], home)
			}
			out, err := cloneGitHubZip(args[1], dest, home)
			if err != nil {
				fmt.Fprintf(stderr, "git %s: %v\n", args[0], err)
				return 1
			}
			fmt.Fprintf(stdout, "Synced repository archive into %s\n", out)
			return 0
		}
		if len(args) >= 1 && args[0] == "status" {
			cwd, _ := os.Getwd()
			fmt.Fprintf(stdout, "On workspace %s (Openagent Git Archive Sync)\n", cwd)
			return 0
		}
		fmt.Fprintln(stdout, "Openagent sandbox git: supported subcommands 'git clone <owner/repo|url> [dir]', 'git pull <owner/repo|url>', 'git status'")
		return 0
	default:
		fmt.Fprintf(stderr, "%s: not available in in-app sandbox shell (type 'help' for built-in Linux tools, or use Connect to PC / Remote SSH)\n", cmd)
		return 127
	}
}

func runTarBuiltin(args []string, home string, stdout, stderr io.Writer) int {
	if len(args) < 2 {
		fmt.Fprintln(stderr, "usage: tar [-c|-x|-t] [-z] -f <archive.tar[.gz]> [paths...]")
		return 1
	}
	mode := 't'
	useGzip := false
	archive := ""
	var items []string
	for i := 0; i < len(args); i++ {
		a := args[i]
		if strings.HasPrefix(a, "-") {
			if strings.Contains(a, "c") {
				mode = 'c'
			} else if strings.Contains(a, "x") {
				mode = 'x'
			} else if strings.Contains(a, "t") {
				mode = 't'
			}
			if strings.Contains(a, "z") {
				useGzip = true
			}
			if strings.Contains(a, "f") && i+1 < len(args) {
				archive = expandShellPath(args[i+1], home)
				i++
			}
		} else if archive == "" {
			archive = expandShellPath(a, home)
		} else {
			items = append(items, a)
		}
	}
	if archive == "" {
		fmt.Fprintln(stderr, "tar: missing archive path (-f)")
		return 1
	}
	if mode == 'c' {
		f, err := os.OpenFile(archive, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o644)
		if err != nil {
			fmt.Fprintf(stderr, "tar: %v\n", err)
			return 1
		}
		defer f.Close()
		var outW io.Writer = f
		var gw *gzip.Writer
		if useGzip || strings.HasSuffix(archive, ".gz") || strings.HasSuffix(archive, ".tgz") {
			gw = gzip.NewWriter(f)
			outW = gw
		}
		tw := tar.NewWriter(outW)
		for _, item := range items {
			src := expandShellPath(item, home)
			_ = filepath.Walk(src, func(p string, info os.FileInfo, wErr error) error {
				if wErr != nil {
					return nil
				}
				hdr, hErr := tar.FileInfoHeader(info, "")
				if hErr != nil {
					return nil
				}
				hdr.Name = filepath.ToSlash(p)
				if rel, rErr := filepath.Rel(filepath.Dir(src), p); rErr == nil {
					hdr.Name = filepath.ToSlash(rel)
				}
				if err := tw.WriteHeader(hdr); err != nil {
					return err
				}
				if info.Mode().IsRegular() {
					rf, rErr := os.Open(p)
					if rErr == nil {
						_, _ = io.Copy(tw, rf)
						_ = rf.Close()
					}
				}
				return nil
			})
		}
		_ = tw.Close()
		if gw != nil {
			_ = gw.Close()
		}
		return 0
	}

	f, err := os.Open(archive)
	if err != nil {
		fmt.Fprintf(stderr, "tar: %v\n", err)
		return 1
	}
	defer f.Close()
	var inR io.Reader = f
	if useGzip || strings.HasSuffix(archive, ".gz") || strings.HasSuffix(archive, ".tgz") {
		gr, gErr := gzip.NewReader(f)
		if gErr != nil {
			fmt.Fprintf(stderr, "tar: %v\n", gErr)
			return 1
		}
		defer gr.Close()
		inR = gr
	}
	tr := tar.NewReader(inR)
	cwd, _ := os.Getwd()
	cleanRoot := filepath.Clean(cwd)
	for {
		hdr, tErr := tr.Next()
		if errors.Is(tErr, io.EOF) {
			break
		}
		if tErr != nil {
			fmt.Fprintf(stderr, "tar: %v\n", tErr)
			return 1
		}
		if mode == 't' {
			fmt.Fprintln(stdout, hdr.Name)
			continue
		}
		target := filepath.Clean(filepath.Join(cleanRoot, hdr.Name))
		if !strings.HasPrefix(target, cleanRoot+string(os.PathSeparator)) && target != cleanRoot {
			fmt.Fprintf(stderr, "tar: unsafe path %s\n", hdr.Name)
			return 1
		}
		if hdr.Typeflag == tar.TypeDir {
			_ = os.MkdirAll(target, 0o755)
		} else if hdr.Typeflag == tar.TypeReg {
			_ = os.MkdirAll(filepath.Dir(target), 0o755)
			outF, oErr := os.OpenFile(target, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o644)
			if oErr == nil {
				_, _ = io.Copy(outF, tr)
				_ = outF.Close()
			}
		}
	}
	return 0
}

func runZipBuiltin(cmd string, args []string, home string, stdout, stderr io.Writer) int {
	if cmd == "unzip" {
		if len(args) == 0 {
			fmt.Fprintln(stderr, "usage: unzip <archive.zip> [-d dir]")
			return 1
		}
		zipPath := expandShellPath(args[0], home)
		destDir, _ := os.Getwd()
		for i := 1; i < len(args)-1; i++ {
			if args[i] == "-d" {
				destDir = expandShellPath(args[i+1], home)
			}
		}
		zr, err := zip.OpenReader(zipPath)
		if err != nil {
			fmt.Fprintf(stderr, "unzip: %v\n", err)
			return 1
		}
		defer zr.Close()
		cleanDest := filepath.Clean(destDir)
		for _, f := range zr.File {
			target := filepath.Clean(filepath.Join(cleanDest, f.Name))
			if !strings.HasPrefix(target, cleanDest+string(os.PathSeparator)) && target != cleanDest {
				continue
			}
			if f.FileInfo().IsDir() {
				_ = os.MkdirAll(target, 0o755)
				continue
			}
			_ = os.MkdirAll(filepath.Dir(target), 0o755)
			rc, rErr := f.Open()
			if rErr == nil {
				wf, wErr := os.OpenFile(target, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o644)
				if wErr == nil {
					_, _ = io.Copy(wf, rc)
					_ = wf.Close()
				}
				_ = rc.Close()
			}
			fmt.Fprintf(stdout, "  inflating: %s\n", f.Name)
		}
		return 0
	}
	if len(args) < 2 {
		fmt.Fprintln(stderr, "usage: zip <archive.zip> <files...>")
		return 1
	}
	outPath := expandShellPath(args[0], home)
	wf, err := os.OpenFile(outPath, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o644)
	if err != nil {
		fmt.Fprintf(stderr, "zip: %v\n", err)
		return 1
	}
	defer wf.Close()
	zw := zip.NewWriter(wf)
	for _, item := range args[1:] {
		if strings.HasPrefix(item, "-") {
			continue
		}
		src := expandShellPath(item, home)
		_ = filepath.Walk(src, func(p string, info os.FileInfo, wErr error) error {
			if wErr != nil || info.IsDir() {
				return nil
			}
			rel, rErr := filepath.Rel(filepath.Dir(src), p)
			if rErr != nil {
				rel = filepath.Base(p)
			}
			w, cErr := zw.Create(filepath.ToSlash(rel))
			if cErr != nil {
				return nil
			}
			rf, oErr := os.Open(p)
			if oErr == nil {
				_, _ = io.Copy(w, rf)
				_ = rf.Close()
			}
			return nil
		})
	}
	_ = zw.Close()
	return 0
}

func computeDigest(cmd string, data []byte) string {
	switch cmd {
	case "md5sum":
		return fmt.Sprintf("%x", md5.Sum(data))
	case "sha1sum":
		return fmt.Sprintf("%x", sha1.Sum(data))
	default:
		return fmt.Sprintf("%x", sha256.Sum256(data))
	}
}

func readInputOrFile(arg, home string, stdin io.Reader) ([]byte, error) {
	if arg == "" || arg == "-" {
		return io.ReadAll(stdin)
	}
	return os.ReadFile(expandShellPath(arg, home))
}

func splitLinesClean(b []byte) []string {
	s := strings.TrimSuffix(string(b), "\n")
	if s == "" {
		return nil
	}
	return strings.Split(s, "\n")
}

func expandTrRange(spec string) string {
	switch spec {
	case "a-z":
		return "abcdefghijklmnopqrstuvwxyz"
	case "A-Z":
		return "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
	case "0-9":
		return "0123456789"
	default:
		return spec
	}
}

func isEnvIdent(s string) bool {
	if s == "" {
		return false
	}
	for i, r := range s {
		if !((r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || r == '_' || (i > 0 && r >= '0' && r <= '9')) {
			return false
		}
	}
	return true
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

func splitShellTokens(s string, expandVars bool) []string {
	var out []string
	var cur strings.Builder
	var quote rune
	runes := []rune(s)
	for i := 0; i < len(runes); i++ {
		r := runes[i]
		if quote == '\'' {
			if r == '\'' {
				quote = 0
			} else {
				cur.WriteRune(r)
			}
			continue
		}
		if expandVars && r == '$' {
			name, advance := readVarName(runes[i+1:])
			if advance > 0 {
				cur.WriteString(os.Getenv(name))
				i += advance
				continue
			}
		}
		switch {
		case quote == '"':
			if r == '"' {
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

func readVarName(rest []rune) (string, int) {
	if len(rest) == 0 {
		return "", 0
	}
	if rest[0] == '{' {
		for j := 1; j < len(rest); j++ {
			if rest[j] == '}' {
				return string(rest[1:j]), j + 1
			}
		}
		return "", 0
	}
	var b strings.Builder
	for j := 0; j < len(rest); j++ {
		r := rest[j]
		if !((r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || r == '_' || (j > 0 && r >= '0' && r <= '9')) {
			break
		}
		b.WriteRune(r)
	}
	name := b.String()
	return name, len([]rune(name))
}
