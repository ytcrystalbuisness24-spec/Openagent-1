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
	if code := execShellLine("cat ~/projects/hello.txt | tr a-z A-Z | grep LINE2 | wc -l", home, &out, &errBuf); code != 0 {
		t.Fatalf("pipe chain failed: %d %s", code, errBuf.String())
	}
	if strings.TrimSpace(out.String()) != "1" {
		t.Fatalf("expected 1 from pipe chain, got %q", out.String())
	}

	out.Reset()
	if code := execShellLine("export OPENAGENT_TAG=v100 && echo $OPENAGENT_TAG", home, &out, &errBuf); code != 0 {
		t.Fatalf("env var expansion failed: %d", code)
	}
	if strings.TrimSpace(out.String()) != "v100" {
		t.Fatalf("expected v100, got %q", out.String())
	}

	out.Reset()
	if code := execShellLine("tar -czf bundle.tar.gz hello.txt && tar -tf bundle.tar.gz", home, &out, &errBuf); code != 0 {
		t.Fatalf("tar roundtrip failed: %d %s", code, errBuf.String())
	}
	if !strings.Contains(out.String(), "hello.txt") {
		t.Fatalf("expected hello.txt in tar listing, got %q", out.String())
	}

	out.Reset()
	if code := execShellLine("echo hello | base64 | base64 -d", home, &out, &errBuf); code != 0 {
		t.Fatalf("base64 roundtrip failed: %d %s", code, errBuf.String())
	}
	if strings.TrimSpace(out.String()) != "hello" {
		t.Fatalf("expected hello, got %q", out.String())
	}

	out.Reset()
	if code := execShellLine("sha256sum ~/projects/hello.txt", home, &out, &errBuf); code != 0 {
		t.Fatalf("sha256sum failed: %d %s", code, errBuf.String())
	}
	if len(strings.Fields(out.String())) < 2 {
		t.Fatalf("unexpected sha256sum output: %q", out.String())
	}

	out.Reset()
	if code := execShellLine("openagent", home, &out, &errBuf); code != 0 {
		t.Fatalf("openagent info failed: %d", code)
	}
	if !strings.Contains(out.String(), "Openagent v1.0.0") {
		t.Fatalf("unexpected openagent output: %q", out.String())
	}
}
