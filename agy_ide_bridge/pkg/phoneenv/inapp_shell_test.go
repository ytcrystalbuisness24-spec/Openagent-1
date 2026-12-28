package phoneenv

import (
	"bytes"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestInAppShellBasicCommands(t *testing.T) {
	home := t.TempDir()
	proj := filepath.Join(home, "projects")
	_ = os.MkdirAll(proj, 0o755)
	oldWd, _ := os.Getwd()
	defer func() { _ = os.Chdir(oldWd) }()
	if err := os.Chdir(proj); err != nil {
		t.Fatal(err)
	}

	var out, errBuf bytes.Buffer
	if code := execShellLine("mkdir -p demo &&", home, &out, &errBuf); code != 0 {
		t.Fatalf("mkdir failed: %d %s", code, errBuf.String())
	}
	out.Reset()
	errBuf.Reset()
	if code := execShellLine("echo line1 > ~/projects/hello.txt && echo line2 >> ~/projects/hello.txt", home, &out, &errBuf); code != 0 {
		t.Fatalf("redirection failed: %d %s", code, errBuf.String())
	}
	if _, err := os.Stat(filepath.Join(proj, "hello.txt")); err != nil {
		t.Fatalf("expected hello.txt to exist: %v", err)
	}

	out.Reset()
	if code := execShellLine("wc -l ~/projects/hello.txt", home, &out, &errBuf); code != 0 {
		t.Fatalf("wc failed: %d", code)
	}
	if !strings.HasPrefix(strings.TrimSpace(out.String()), "2 ") {
		t.Fatalf("expected 2 lines in wc output, got: %q", out.String())
	}

	out.Reset()
	if code := execShellLine("openagent", home, &out, &errBuf); code != 0 {
		t.Fatalf("openagent info failed: %d", code)
	}
	if !strings.Contains(out.String(), "Openagent v1.0.0") {
		t.Fatalf("unexpected openagent output: %q", out.String())
	}
	out.Reset()
	if code := execShellLine("openforge && basename /data/local/tmp/test.txt", home, &out, &errBuf); code != 0 {
		t.Fatalf("chained commands failed: %d", code)
	}
	if !strings.Contains(out.String(), "test.txt") {
		t.Fatalf("expected basename output in %q", out.String())
	}
}
