package cliutil

import (
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"
)

var termuxMirrorCandidates = []string{
	"https://packages-cf.termux.dev/apt/termux-main",
	"https://grimler.se/termux/termux-main",
	"https://mirror.accum.se/mirror/termux.dev/termux-main",
	"https://packages.termux.dev/apt/termux-main",
}

func ensureTermuxAptMirror(prefix string) {
	aptDir := filepath.Join(prefix, "etc", "apt")
	if st, err := os.Stat(aptDir); err != nil || !st.IsDir() {
		return
	}
	sources := filepath.Join(aptDir, "sources.list")
	raw, _ := os.ReadFile(sources)
	// Avoid touching sources.list if a mirror is already configured cleanly.
	if strings.Contains(string(raw), "termux") && !strings.Contains(string(raw), "termux.org") {
		return
	}
	client := &http.Client{Timeout: 4 * time.Second}
	selected := termuxMirrorCandidates[0]
	for _, m := range termuxMirrorCandidates {
		resp, err := client.Head(m + "/dists/stable/Release")
		if err == nil {
			_ = resp.Body.Close()
			if resp.StatusCode >= 200 && resp.StatusCode < 400 {
				selected = m
				break
			}
		}
	}
	_ = os.WriteFile(sources, []byte("deb "+selected+" stable main\n"), 0o644)
}

// InstallTermuxPackages runs an unattended install through the agent's job logger.
func InstallTermuxPackages(prefix string, run func(bin string, args ...string) error, packages ...string) error {
	ensureTermuxAptMirror(prefix)

	aptGet := filepath.Join(prefix, "bin", "apt-get")
	pkgBin := filepath.Join(prefix, "bin", "pkg")

	bin := pkgBin
	_, aptErr := os.Stat(aptGet)
	if aptErr == nil {
		bin = aptGet
		if err := run(bin, "update"); err != nil {
			// Refresh mirror and retry apt-get update once if mirror failed.
			aptDir := filepath.Join(prefix, "etc", "apt")
			if st, err2 := os.Stat(aptDir); err2 == nil && st.IsDir() {
				_ = os.WriteFile(filepath.Join(aptDir, "sources.list"),
					[]byte("deb "+termuxMirrorCandidates[0]+" stable main\n"), 0o644)
				if retryErr := run(bin, "update"); retryErr == nil {
					err = nil
				}
			}
			if err != nil {
				return err
			}
		}
	} else if _, err := os.Stat(pkgBin); err != nil {
		bin = aptGet
		if err := run(bin, "update"); err != nil {
			return err
		}
	}

	// APT's -y leaves dpkg conffile prompts unanswered. Match bootstrap's
	// policy: take the default, keeping the current file if there is no default.
	args := []string{"install", "-y",
		"-o", "Dpkg::Options::=--force-confdef",
		"-o", "Dpkg::Options::=--force-confold",
	}
	return run(bin, append(args, packages...)...)
}
