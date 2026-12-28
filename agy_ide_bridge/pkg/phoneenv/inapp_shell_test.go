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
	if code := execShellLine("touch ~/projects/hello.txt", home, &out, &errBuf); code != 0 {
		t.Fatalf("touch failed: %d %s", code, errBuf.String())
	}
	if _, err := os.Stat(filepath.Join(proj, "hello.txt")); err != nil {
		t.Fatalf("expected hello.txt to exist: %v", err)
	}

	out.Reset()
	if code := execShellLine("openagent", home, &out, &errBuf); code != 0 {
		t.Fatalf("openagent info failed: %d", code)
	}
	if !strings.Contains(out.String(), "Openagent v1.0.0") {
		t.Fatalf("unexpected openagent output: %q", out.String())
	}
}
