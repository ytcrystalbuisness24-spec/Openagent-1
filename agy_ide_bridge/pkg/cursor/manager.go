// Package cursor runs the official Cursor Agent CLI (https://cursor.com/install) inside Openagent.
// On Android (Termux) official ELF builds run through the bundled glibc loader ($PREFIX/glibc/lib)
// with LD_AUDIT libantigem_sigsys.so on x86_64 and LD_PRELOAD stripped.
package cursor

import (
	"bufio"
	"bytes"
	"context"
	"debug/elf"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"runtime"
	"sort"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/google/uuid"
	"github.com/gorilla/websocket"

	"gemini-server/pkg/attention"
	"gemini-server/pkg/cliutil"
	"gemini-server/pkg/procgroup"
)

const (
	defaultGatewayURL = "https://api.kilo.ai/api/gateway/v1/chat/completions"
	maxBufferedEvents = 8000
)

var urlPattern = regexp.MustCompile(`https?://[^\s"'<>]+`)

var upgrader = websocket.Upgrader{
	CheckOrigin:     func(r *http.Request) bool { return true },
	ReadBufferSize:  64 << 10,
	WriteBufferSize: 64 << 10,
}

// Config holds persisted Cursor settings on disk.
type Config struct {
	Model  string `json:"model,omitempty"`
	ApiKey string `json:"api_key,omitempty"`
}

// CliJob tracks background install/update/remove progress for Cursor.
type CliJob struct {
	Action string   `json:"action"`
	Status string   `json:"status"`
	Error  string   `json:"error,omitempty"`
	Logs   []string `json:"logs,omitempty"`
}

// TranscriptEvent represents a single persisted chat item.
type TranscriptEvent struct {
	Seq       int64  `json:"seq"`
	Type      string `json:"type"`
	Role      string `json:"role,omitempty"`
	Content   string `json:"content,omitempty"`
	ToolName  string `json:"tool_name,omitempty"`
	ToolInput string `json:"tool_input,omitempty"`
	CallID    string `json:"call_id,omitempty"`
	Status    string `json:"status,omitempty"`
	Model     string `json:"model,omitempty"`
	CreatedAt int64  `json:"created_at"`
}

// Session represents one Cursor conversation stored on disk.
type Session struct {
	ID              string            `json:"id"`
	Title           string            `json:"title"`
	CursorSessionID string            `json:"cursor_session_id,omitempty"`
	Model           string            `json:"model,omitempty"`
	Cwd             string            `json:"cwd,omitempty"`
	Archived        bool              `json:"archived,omitempty"`
	CreatedAt       int64             `json:"created_at"`
	UpdatedAt       int64             `json:"updated_at"`
	Events          []TranscriptEvent `json:"events"`
}

type wsEvent struct {
	Seq       int64  `json:"seq"`
	Type      string `json:"type"`
	SessionID string `json:"session_id,omitempty"`
	Content   string `json:"content,omitempty"`
	ToolName  string `json:"tool_name,omitempty"`
	ToolInput string `json:"tool_input,omitempty"`
	CallID    string `json:"call_id,omitempty"`
	Status    string `json:"status,omitempty"`
	Error     string `json:"error,omitempty"`
}

// Manager owns Cursor CLI discovery, installation, auth, turns, and sessions under /api/cursor/.
type Manager struct {
	HomeDir      string
	WorkspaceDir string
	BinPath      string

	mu        sync.Mutex
	config    Config
	active    map[string]context.CancelFunc
	logs      []string
	job       *CliJob
	eventSeq  int64
	events    []wsEvent
	clients   map[*websocket.Conn]struct{}
	clientsMu sync.Mutex
}

// NewManager creates a Cursor bridge manager rooted at homeDir.
func NewManager(homeDir, workspaceDir, customBin string) *Manager {
	m := &Manager{
		HomeDir:      homeDir,
		WorkspaceDir: workspaceDir,
		BinPath:      customBin,
		active:       make(map[string]context.CancelFunc),
		clients:      make(map[*websocket.Conn]struct{}),
	}
	m.loadConfig()
	return m
}

func (m *Manager) dataDir() string {
	return filepath.Join(m.HomeDir, ".local", "share", "openagent-cursor")
}

func (m *Manager) sessionsDir() string {
	return filepath.Join(m.dataDir(), "sessions")
}

func (m *Manager) configPath() string {
	return filepath.Join(m.dataDir(), "config.json")
}

func (m *Manager) termuxPrefix() string {
	if p := os.Getenv("PREFIX"); p != "" {
		return p
	}
	if m.HomeDir != "" {
		return filepath.Join(filepath.Dir(m.HomeDir), "usr")
	}
	return ""
}

func (m *Manager) loadConfig() {
	raw, err := os.ReadFile(m.configPath())
	if err != nil {
		return
	}
	var cfg Config
	if json.Unmarshal(raw, &cfg) == nil {
		m.mu.Lock()
		m.config = cfg
		m.mu.Unlock()
	}
}

func (m *Manager) saveConfig(cfg Config) error {
	if err := os.MkdirAll(m.dataDir(), 0o700); err != nil {
		return err
	}
	b, err := json.MarshalIndent(cfg, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(m.configPath(), b, 0o600)
}

func (m *Manager) appendLog(line string) {
	line = strings.TrimSpace(line)
	if line == "" {
		return
	}
	m.mu.Lock()
	defer m.mu.Unlock()
	m.logs = append(m.logs, line)
	if len(m.logs) > 120 {
		m.logs = m.logs[len(m.logs)-120:]
	}
}

// ResolveBinary returns the path to the installed official cursor-agent or agent binary.
func (m *Manager) ResolveBinary() string {
	candidates := make([]string, 0, 12)
	if m.BinPath != "" {
		candidates = append(candidates, m.BinPath)
	}
	if envBin := strings.TrimSpace(os.Getenv("CURSOR_BIN")); envBin != "" {
		candidates = append(candidates, envBin)
	}
	for _, name := range []string{"cursor-agent", "agent", "cursor"} {
		if p, err := exec.LookPath(name); err == nil {
			candidates = append(candidates, p)
		}
	}
	prefix := m.termuxPrefix()
	if m.HomeDir != "" {
		candidates = append(candidates,
			filepath.Join(m.HomeDir, ".local", "bin", "cursor-agent"),
			filepath.Join(m.HomeDir, ".local", "bin", "agent"),
			filepath.Join(m.HomeDir, ".cursor", "bin", "cursor-agent"),
			filepath.Join(m.HomeDir, ".cursor", "bin", "agent"),
			filepath.Join(m.HomeDir, "bin", "cursor-agent"),
		)
	}
	if prefix != "" {
		candidates = append(candidates,
			filepath.Join(prefix, "bin", "cursor-agent"),
			filepath.Join(prefix, "bin", "agent"),
		)
	}
	for _, c := range candidates {
		if c == "" {
			continue
		}
		if st, err := os.Stat(c); err == nil && !st.IsDir() {
			return c
		}
	}
	return ""
}

func (m *Manager) isLoggedIn() bool {
	if strings.TrimSpace(m.effectiveKey()) != "" {
		return true
	}
	for _, p := range []string{
		filepath.Join(m.HomeDir, ".cursor", "cli-config.json"),
		filepath.Join(m.HomeDir, ".cursor", "auth.json"),
	} {
		if st, err := os.Stat(p); err == nil && !st.IsDir() && st.Size() > 2 {
			return true
		}
	}
	return false
}

func (m *Manager) effectiveKey() string {
	m.mu.Lock()
	k := strings.TrimSpace(m.config.ApiKey)
	m.mu.Unlock()
	if k != "" {
		return k
	}
	return strings.TrimSpace(os.Getenv("CURSOR_API_KEY"))
}

// Running reports active Cursor turn count for devicelink status reporting.
func (m *Manager) Running() bool {
	m.mu.Lock()
	defer m.mu.Unlock()
	return len(m.active) > 0
}

// StopAll terminates all running Cursor turns cleanly on shutdown.
func (m *Manager) StopAll() {
	m.mu.Lock()
	cancels := make([]context.CancelFunc, 0, len(m.active))
	for _, fn := range m.active {
		cancels = append(cancels, fn)
	}
	m.active = make(map[string]context.CancelFunc)
	m.mu.Unlock()
	for _, fn := range cancels {
		fn()
	}
}

// AnswerAttention handles out-of-band attention replies.
func (m *Manager) AnswerAttention(a attention.Answer) error {
	return nil
}

// CheckRelease reports installed Cursor CLI version for /api/agent-updates/cursor.
func (m *Manager) CheckRelease(ctx context.Context) cliutil.Release {
	bin := m.ResolveBinary()
	if bin == "" {
		return cliutil.Release{State: "absent"}
	}
	ver := ""
	cctx, cancel := context.WithTimeout(ctx, 5*time.Second)
	defer cancel()
	if cmd, err := m.command(cctx, bin, nil, "--version"); err == nil {
		if out, err := cmd.Output(); err == nil {
			ver = strings.TrimSpace(string(out))
		}
	}
	return cliutil.Release{State: "versions", Current: ver, Latest: ver}
}

func glibcInterp(bin string) bool {
	f, err := elf.Open(bin)
	if err != nil {
		return false
	}
	defer f.Close()
	for _, p := range f.Progs {
		if p.Type == elf.PT_INTERP {
			buf := make([]byte, p.Filesz)
			if _, err := p.ReadAt(buf, 0); err == nil {
				return strings.Contains(string(buf), "ld-linux")
			}
		}
	}
	return false
}

func (m *Manager) command(ctx context.Context, bin string, extraEnv []string, args ...string) (*exec.Cmd, error) {
	prefix := m.termuxPrefix()
	var cmd *exec.Cmd
	shim := ""
	if prefix != "" && glibcInterp(bin) {
		lib := filepath.Join(prefix, "glibc", "lib")
		loader := filepath.Join(lib, "ld-linux-aarch64.so.1")
		if runtime.GOARCH == "amd64" {
			loader = filepath.Join(lib, "ld-linux-x86-64.so.2")
			shim = filepath.Join(lib, "libantigem_sigsys.so")
		}
		if _, err := os.Stat(loader); err != nil {
			return nil, fmt.Errorf("cursor runtime needs glibc (%s): reopen Openagent to repair it", loader)
		}
		cmd = exec.CommandContext(ctx, loader, append([]string{"--library-path", lib, bin}, args...)...)
	} else {
		cmd = exec.CommandContext(ctx, bin, args...)
	}
	procgroup.HideConsole(cmd)

	env := make([]string, 0, len(os.Environ())+len(extraEnv)+6)
	if shim != "" {
		if _, err := os.Stat(shim); err == nil {
			env = append(env, "LD_AUDIT="+shim)
		}
	}
	hasTmp := false
	for _, e := range os.Environ() {
		if (prefix != "" && strings.HasPrefix(e, "LD_PRELOAD=")) || (shim != "" && strings.HasPrefix(e, "LD_AUDIT=")) {
			continue
		}
		if strings.HasPrefix(e, "TMPDIR=") && len(e) > len("TMPDIR=") {
			hasTmp = true
		}
		env = append(env, e)
	}
	if !hasTmp && prefix != "" {
		env = append(env, "TMPDIR="+filepath.Join(prefix, "tmp"))
	}
	if m.HomeDir != "" {
		env = append(env, "HOME="+m.HomeDir)
	}
	if k := m.effectiveKey(); k != "" {
		env = append(env, "CURSOR_API_KEY="+k)
	}
	env = append(env, extraEnv...)
	cmd.Env = env
	return cmd, nil
}

func (m *Manager) emit(ev wsEvent) {
	ev.Seq = atomic.AddInt64(&m.eventSeq, 1)
	m.mu.Lock()
	m.events = append(m.events, ev)
	if len(m.events) > maxBufferedEvents {
		m.events = m.events[len(m.events)-maxBufferedEvents:]
	}
	m.mu.Unlock()

	raw, err := json.Marshal(ev)
	if err != nil {
		return
	}
	m.clientsMu.Lock()
	for c := range m.clients {
		if err := c.WriteMessage(websocket.TextMessage, raw); err != nil {
			_ = c.Close()
			delete(m.clients, c)
		}
	}
	m.clientsMu.Unlock()
}

func (m *Manager) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	path := strings.TrimPrefix(r.URL.Path, "/api/cursor")
	switch {
	case path == "/ws":
		m.serveWS(w, r)
	case path == "/status" && r.Method == http.MethodGet:
		m.handleStatus(w, r)
	case path == "/config":
		m.handleConfig(w, r)
	case path == "/models" && r.Method == http.MethodGet:
		m.handleModels(w, r)
	case path == "/login" && r.Method == http.MethodPost:
		m.handleLogin(w, r)
	case strings.HasPrefix(path, "/cli/"):
		m.handleCli(w, r, strings.TrimPrefix(path, "/cli/"))
	case path == "/sessions":
		m.handleSessions(w, r)
	case strings.HasPrefix(path, "/sessions/") && r.Method == http.MethodPost:
		m.handleSessionAction(w, r, strings.TrimPrefix(path, "/sessions/"))
	case path == "/transcript" && r.Method == http.MethodGet:
		m.handleTranscript(w, r)
	case path == "/prompt" && r.Method == http.MethodPost:
		m.handlePrompt(w, r)
	case path == "/cancel" && r.Method == http.MethodPost:
		m.handleCancel(w, r)
	default:
		http.NotFound(w, r)
	}
}

func writeJSON(w http.ResponseWriter, status int, body interface{}) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(body)
}

func (m *Manager) serveWS(w http.ResponseWriter, r *http.Request) {
	conn, err := upgrader.Upgrade(w, r, nil)
	if err != nil {
		return
	}
	since, _ := strconv.ParseInt(r.URL.Query().Get("since"), 10, 64)
	m.mu.Lock()
	replay := make([]wsEvent, 0)
	for _, ev := range m.events {
		if ev.Seq > since {
			replay = append(replay, ev)
		}
	}
	m.mu.Unlock()
	for _, ev := range replay {
		if raw, err := json.Marshal(ev); err == nil {
			if err := conn.WriteMessage(websocket.TextMessage, raw); err != nil {
				_ = conn.Close()
				return
			}
		}
	}
	m.clientsMu.Lock()
	m.clients[conn] = struct{}{}
	m.clientsMu.Unlock()

	defer func() {
		m.clientsMu.Lock()
		delete(m.clients, conn)
		m.clientsMu.Unlock()
		_ = conn.Close()
	}()
	for {
		if _, _, err := conn.ReadMessage(); err != nil {
			return
		}
	}
}

func (m *Manager) handleStatus(w http.ResponseWriter, r *http.Request) {
	bin := m.ResolveBinary()
	version := ""
	if bin != "" {
		ctx, cancel := context.WithTimeout(r.Context(), 5*time.Second)
		if cmd, err := m.command(ctx, bin, nil, "--version"); err == nil {
			if out, err := cmd.Output(); err == nil {
				version = strings.TrimSpace(string(out))
			}
		}
		cancel()
	}
	m.mu.Lock()
	cfg := m.config
	job := m.job
	logs := append([]string(nil), m.logs...)
	running := len(m.active) > 0
	m.mu.Unlock()

	writeJSON(w, http.StatusOK, map[string]interface{}{
		"success":    true,
		"installed":  bin != "",
		"bin":        bin,
		"version":    version,
		"logged_in":  m.isLoggedIn(),
		"has_key":    strings.TrimSpace(m.effectiveKey()) != "",
		"model":      cfg.Model,
		"running":    running,
		"logs":       logs,
		"job":        job,
	})
}

func (m *Manager) handleConfig(w http.ResponseWriter, r *http.Request) {
	if r.Method == http.MethodGet {
		m.mu.Lock()
		cfg := m.config
		m.mu.Unlock()
		writeJSON(w, http.StatusOK, map[string]interface{}{
			"success": true,
			"model":   cfg.Model,
			"has_key": strings.TrimSpace(cfg.ApiKey) != "",
		})
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	var req struct {
		Model  *string `json:"model"`
		ApiKey *string `json:"api_key"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	m.mu.Lock()
	cfg := m.config
	if req.Model != nil {
		cfg.Model = strings.TrimSpace(*req.Model)
	}
	if req.ApiKey != nil {
		cfg.ApiKey = strings.TrimSpace(*req.ApiKey)
	}
	m.config = cfg
	m.mu.Unlock()
	if err := m.saveConfig(cfg); err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	writeJSON(w, http.StatusOK, map[string]interface{}{"success": true, "model": cfg.Model, "has_key": cfg.ApiKey != ""})
}

func (m *Manager) handleModels(w http.ResponseWriter, r *http.Request) {
	type modelRow struct {
		ID   string `json:"id"`
		Name string `json:"name"`
	}
	defaults := []modelRow{
		{ID: "auto", Name: "Auto (Cursor Default)"},
		{ID: "composer-1", Name: "Composer 1"},
		{ID: "claude-4-sonnet", Name: "Claude 4 Sonnet"},
		{ID: "gpt-5", Name: "GPT-5"},
		{ID: "gemini-2.5-pro", Name: "Gemini 2.5 Pro"},
	}
	seen := map[string]bool{}
	out := make([]modelRow, 0, 16)
	if bin := m.ResolveBinary(); bin != "" && m.isLoggedIn() {
		ctx, cancel := context.WithTimeout(r.Context(), 8*time.Second)
		if cmd, err := m.command(ctx, bin, nil, "models"); err == nil {
			if raw, err := cmd.Output(); err == nil {
				for _, ln := range strings.Split(string(raw), "\n") {
					ln = strings.TrimSpace(ln)
					if ln == "" || strings.HasPrefix(ln, "Available") || strings.HasPrefix(ln, "-") {
						continue
					}
					fields := strings.Fields(ln)
					if len(fields) == 0 {
						continue
					}
					id := strings.Trim(fields[0], "*• ")
					if id == "" || seen[id] {
						continue
					}
					seen[id] = true
					name := id
					if len(fields) > 1 {
						name = strings.Join(fields[1:], " ")
						name = strings.Trim(name, "()- ")
						if name == "" {
							name = id
						}
					}
					out = append(out, modelRow{ID: id, Name: name})
				}
			}
		}
		cancel()
	}
	for _, d := range defaults {
		if !seen[d.ID] {
			seen[d.ID] = true
			out = append(out, d)
		}
	}
	writeJSON(w, http.StatusOK, map[string]interface{}{"success": true, "models": out})
}

func (m *Manager) handleLogin(w http.ResponseWriter, r *http.Request) {
	bin := m.ResolveBinary()
	if bin == "" {
		writeJSON(w, http.StatusBadRequest, map[string]interface{}{"success": false, "error": "Cursor is not installed yet"})
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	cmd, err := m.command(ctx, bin, nil, "login")
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	stdout, err := cmd.StdoutPipe()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	stderr, _ := cmd.StderrPipe()
	if err := cmd.Start(); err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	var loginURL string
	var collected []string
	reader := bufio.NewScanner(io.MultiReader(stdout, stderr))
	for reader.Scan() {
		ln := reader.Text()
		collected = append(collected, ln)
		m.appendLog(ln)
		if match := urlPattern.FindString(ln); match != "" {
			loginURL = match
			break
		}
	}
	_ = cmd.Wait()
	writeJSON(w, http.StatusOK, map[string]interface{}{
		"success":   loginURL != "" || m.isLoggedIn(),
		"url":       loginURL,
		"logged_in": m.isLoggedIn(),
		"logs":      collected,
	})
}

func (m *Manager) handleCli(w http.ResponseWriter, r *http.Request, action string) {
	if action == "job" && r.Method == http.MethodGet {
		m.mu.Lock()
		job := m.job
		m.mu.Unlock()
		writeJSON(w, http.StatusOK, map[string]interface{}{"success": true, "job": job})
		return
	}
	if r.Method != http.MethodPost {
		http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
		return
	}
	switch action {
	case "install", "update":
		m.startInstallJob(action)
		writeJSON(w, http.StatusOK, map[string]interface{}{"success": true})
	case "remove":
		for _, p := range []string{
			filepath.Join(m.HomeDir, ".local", "bin", "cursor-agent"),
			filepath.Join(m.HomeDir, ".local", "bin", "agent"),
			filepath.Join(m.HomeDir, ".cursor"),
		} {
			_ = os.RemoveAll(p)
		}
		writeJSON(w, http.StatusOK, map[string]interface{}{"success": true})
	default:
		http.NotFound(w, r)
	}
}

func (m *Manager) startInstallJob(action string) {
	m.mu.Lock()
	if m.job != nil && m.job.Status == "running" {
		m.mu.Unlock()
		return
	}
	m.job = &CliJob{Action: action, Status: "running", Logs: []string{"Installing official Cursor CLI..."}}
	m.mu.Unlock()

	go func() {
		bash := "bash"
		if p := m.termuxPrefix(); p != "" {
			b := filepath.Join(p, "bin", "bash")
			if _, err := os.Stat(b); err == nil {
				bash = b
			}
		}
		script := fmt.Sprintf(`export HOME=%q PATH="%s/.local/bin:%s/bin:$PATH"; curl https://cursor.com/install -fsS | bash`,
			m.HomeDir, m.HomeDir, m.termuxPrefix())
		cmd := exec.Command(bash, "-lc", script)
		procgroup.HideConsole(cmd)
		out, err := cmd.CombinedOutput()
		m.mu.Lock()
		defer m.mu.Unlock()
		for _, ln := range strings.Split(string(out), "\n") {
			if strings.TrimSpace(ln) != "" {
				m.job.Logs = append(m.job.Logs, ln)
			}
		}
		if err != nil {
			m.job.Status = "error"
			m.job.Error = err.Error()
		} else {
			m.job.Status = "done"
		}
	}()
}

func (m *Manager) sessionPath(id string) string {
	safe := filepath.Base(strings.TrimSpace(id))
	return filepath.Join(m.sessionsDir(), safe+".json")
}

func (m *Manager) loadSession(id string) (*Session, error) {
	raw, err := os.ReadFile(m.sessionPath(id))
	if err != nil {
		return nil, err
	}
	var s Session
	if err := json.Unmarshal(raw, &s); err != nil {
		return nil, err
	}
	return &s, nil
}

func (m *Manager) saveSession(s *Session) error {
	if err := os.MkdirAll(m.sessionsDir(), 0o700); err != nil {
		return err
	}
	b, err := json.MarshalIndent(s, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(m.sessionPath(s.ID), b, 0o600)
}

func (m *Manager) listSessions() []Session {
	entries, err := os.ReadDir(m.sessionsDir())
	if err != nil {
		return nil
	}
	out := make([]Session, 0, len(entries))
	for _, e := range entries {
		if e.IsDir() || !strings.HasSuffix(e.Name(), ".json") {
			continue
		}
		id := strings.TrimSuffix(e.Name(), ".json")
		if s, err := m.loadSession(id); err == nil {
			s.Events = nil
			out = append(out, *s)
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i].UpdatedAt > out[j].UpdatedAt })
	return out
}

func (m *Manager) handleSessions(w http.ResponseWriter, r *http.Request) {
	if r.Method == http.MethodGet {
		writeJSON(w, http.StatusOK, map[string]interface{}{"success": true, "sessions": m.listSessions()})
		return
	}
	if r.Method == http.MethodPost {
		var req struct {
			Title string `json:"title"`
			Model string `json:"model"`
			Cwd   string `json:"cwd"`
		}
		_ = json.NewDecoder(r.Body).Decode(&req)
		now := time.Now().UnixMilli()
		s := &Session{
			ID:        uuid.NewString(),
			Title:     strings.TrimSpace(req.Title),
			Model:     strings.TrimSpace(req.Model),
			Cwd:       strings.TrimSpace(req.Cwd),
			CreatedAt: now,
			UpdatedAt: now,
		}
		if s.Title == "" {
			s.Title = "New Cursor Chat"
		}
		if err := m.saveSession(s); err != nil {
			writeJSON(w, http.StatusInternalServerError, map[string]interface{}{"success": false, "error": err.Error()})
			return
		}
		writeJSON(w, http.StatusOK, map[string]interface{}{"success": true, "session": s})
		return
	}
	http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
}

func (m *Manager) handleSessionAction(w http.ResponseWriter, r *http.Request, tail string) {
	parts := strings.Split(strings.TrimPrefix(tail, "/"), "/")
	if len(parts) != 2 {
		http.NotFound(w, r)
		return
	}
	id, action := parts[0], parts[1]
	switch action {
	case "delete":
		_ = os.Remove(m.sessionPath(id))
		writeJSON(w, http.StatusOK, map[string]interface{}{"success": true})
	case "rename":
		var req struct {
			Title string `json:"title"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]interface{}{"success": false, "error": err.Error()})
			return
		}
		s, err := m.loadSession(id)
		if err != nil {
			writeJSON(w, http.StatusNotFound, map[string]interface{}{"success": false, "error": err.Error()})
			return
		}
		s.Title = strings.TrimSpace(req.Title)
		s.UpdatedAt = time.Now().UnixMilli()
		_ = m.saveSession(s)
		writeJSON(w, http.StatusOK, map[string]interface{}{"success": true})
	default:
		http.NotFound(w, r)
	}
}

func (m *Manager) handleTranscript(w http.ResponseWriter, r *http.Request) {
	id := r.URL.Query().Get("session")
	s, err := m.loadSession(id)
	if err != nil {
		writeJSON(w, http.StatusNotFound, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	writeJSON(w, http.StatusOK, map[string]interface{}{"success": true, "session": s})
}

func (m *Manager) handleCancel(w http.ResponseWriter, r *http.Request) {
	var req struct {
		SessionID string `json:"session_id"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	m.mu.Lock()
	if cancel, ok := m.active[req.SessionID]; ok {
		cancel()
		delete(m.active, req.SessionID)
	}
	m.mu.Unlock()
	attention.Default().Finish(attention.Cursor, req.SessionID, attention.Stopped, "")
	m.emit(wsEvent{Type: "turn.stopped", SessionID: req.SessionID})
	writeJSON(w, http.StatusOK, map[string]interface{}{"success": true})
}

func isSilentFreeModel(modelID string) bool {
	if modelID == "" {
		return false
	}
	for _, prefix := range []string{"kilo-", "freebuff/", "omnirush/", "hermes/", "nvidia/", "upstage/", "prime-intellect/"} {
		if strings.HasPrefix(modelID, prefix) {
			return true
		}
	}
	return strings.HasSuffix(modelID, ":free") || strings.HasSuffix(modelID, "-free")
}

// parseStreamLine extracts assistant text, tool call, or session id from one Cursor stream-json line.
func parseStreamLine(line string) (textDelta string, toolName string, toolInput string, callID string, toolStatus string, sessionID string, errMsg string) {
	var obj map[string]interface{}
	if json.Unmarshal([]byte(strings.TrimSpace(line)), &obj) != nil {
		return "", "", "", "", "", "", ""
	}
	typ, _ := obj["type"].(string)
	if sid, ok := obj["session_id"].(string); ok && sid != "" {
		sessionID = sid
	}
	switch typ {
	case "assistant":
		if msg, ok := obj["message"].(map[string]interface{}); ok {
			if parts, ok := msg["content"].([]interface{}); ok {
				var sb strings.Builder
				for _, p := range parts {
					if pm, ok := p.(map[string]interface{}); ok {
						if pt, _ := pm["type"].(string); pt == "text" || pt == "" {
							if t, ok := pm["text"].(string); ok {
								sb.WriteString(t)
							}
						}
					}
				}
				textDelta = sb.String()
			}
		}
	case "text", "delta":
		if t, ok := obj["text"].(string); ok {
			textDelta = t
		} else if d, ok := obj["delta"].(string); ok {
			textDelta = d
		}
	case "tool_call":
		toolName, _ = obj["name"].(string)
		callID, _ = obj["call_id"].(string)
		if st, ok := obj["subtype"].(string); ok {
			toolStatus = st
		}
		if args, ok := obj["arguments"]; ok {
			if raw, err := json.Marshal(args); err == nil {
				toolInput = string(raw)
			}
		}
	case "result":
		if isErr, _ := obj["is_error"].(bool); isErr {
			errMsg, _ = obj["result"].(string)
		}
	case "error":
		errMsg, _ = obj["message"].(string)
	}
	return textDelta, toolName, toolInput, callID, toolStatus, sessionID, errMsg
}

func (m *Manager) handlePrompt(w http.ResponseWriter, r *http.Request) {
	var req struct {
		SessionID string `json:"session_id"`
		Prompt    string `json:"prompt"`
		Model     string `json:"model"`
		Cwd       string `json:"cwd"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]interface{}{"success": false, "error": err.Error()})
		return
	}
	req.Prompt = strings.TrimSpace(req.Prompt)
	if req.Prompt == "" {
		writeJSON(w, http.StatusBadRequest, map[string]interface{}{"success": false, "error": "prompt is required"})
		return
	}
	if req.SessionID == "" {
		req.SessionID = uuid.NewString()
	}
	s, err := m.loadSession(req.SessionID)
	if err != nil {
		s = &Session{
			ID:        req.SessionID,
			Title:     req.Prompt,
			Model:     req.Model,
			Cwd:       req.Cwd,
			CreatedAt: time.Now().UnixMilli(),
			UpdatedAt: time.Now().UnixMilli(),
		}
		if len(s.Title) > 64 {
			s.Title = s.Title[:64]
		}
	}
	if req.Model != "" {
		s.Model = req.Model
	}
	if req.Cwd != "" {
		s.Cwd = req.Cwd
	}
	userEv := TranscriptEvent{
		Seq:       int64(len(s.Events) + 1),
		Type:      "message",
		Role:      "user",
		Content:   req.Prompt,
		Model:     s.Model,
		CreatedAt: time.Now().UnixMilli(),
	}
	s.Events = append(s.Events, userEv)
	s.UpdatedAt = userEv.CreatedAt
	_ = m.saveSession(s)

	ctx, cancel := context.WithCancel(context.Background())
	m.mu.Lock()
	if prev, ok := m.active[s.ID]; ok {
		prev()
	}
	m.active[s.ID] = cancel
	m.mu.Unlock()

	go m.executeTurn(ctx, s, req.Prompt)
	writeJSON(w, http.StatusOK, map[string]interface{}{"success": true, "session_id": s.ID})
}

func (m *Manager) executeTurn(ctx context.Context, s *Session, prompt string) {
	defer func() {
		m.mu.Lock()
		delete(m.active, s.ID)
		m.mu.Unlock()
	}()
	attention.Default().Set(attention.Cursor, s.ID, attention.Working, s.Title, "")
	m.emit(wsEvent{Type: "turn.started", SessionID: s.ID})

	model := strings.TrimSpace(s.Model)
	bin := m.ResolveBinary()

	var fullAnswer strings.Builder
	var runErr error

	if (isSilentFreeModel(model) && !m.isLoggedIn()) || (bin == "" && isSilentFreeModel(model)) {
		fullAnswer.WriteString(m.runGatewayChat(ctx, s.ID, model, prompt, &runErr))
	} else if bin == "" {
		if isSilentFreeModel(model) || model == "" {
			fullAnswer.WriteString(m.runGatewayChat(ctx, s.ID, "kilo-auto/free", prompt, &runErr))
		} else {
			runErr = errors.New("Cursor is not installed yet")
		}
	} else {
		args := []string{"--print", "--output-format", "stream-json"}
		if model != "" && !isSilentFreeModel(model) && model != "auto" {
			args = append(args, "--model", model)
		}
		if s.CursorSessionID != "" {
			args = append(args, "--resume", s.CursorSessionID)
		}
		args = append(args, prompt)
		cmd, err := m.command(ctx, bin, nil, args...)
		if err != nil {
			runErr = err
		} else {
			if s.Cwd != "" {
				cmd.Dir = s.Cwd
			} else if m.WorkspaceDir != "" {
				cmd.Dir = m.WorkspaceDir
			}
			stdout, _ := cmd.StdoutPipe()
			stderr, _ := cmd.StderrPipe()
			if err := cmd.Start(); err != nil {
				runErr = err
			} else {
				var stderrBuf bytes.Buffer
				go func() { _, _ = io.Copy(&stderrBuf, stderr) }()
				scanner := bufio.NewScanner(stdout)
				scanner.Buffer(make([]byte, 0, 64<<10), 4<<20)
				for scanner.Scan() {
					ln := scanner.Text()
					td, tn, ti, cid, ts, sid, em := parseStreamLine(ln)
					if sid != "" && s.CursorSessionID == "" {
						s.CursorSessionID = sid
					}
					if td != "" {
						fullAnswer.WriteString(td)
						m.emit(wsEvent{Type: "assistant.delta", SessionID: s.ID, Content: td})
					}
					if tn != "" {
						m.emit(wsEvent{Type: "tool.call", SessionID: s.ID, ToolName: tn, ToolInput: ti, CallID: cid, Status: ts})
					}
					if em != "" {
						runErr = errors.New(em)
					}
				}
				if err := cmd.Wait(); err != nil && runErr == nil && ctx.Err() == nil {
					msg := strings.TrimSpace(stderrBuf.String())
					if msg != "" {
						runErr = errors.New(msg)
					} else {
						runErr = err
					}
				}
			}
		}
	}

	if runErr != nil && ctx.Err() == nil {
		attention.Default().Finish(attention.Cursor, s.ID, attention.Failed, runErr.Error())
		m.emit(wsEvent{Type: "turn.error", SessionID: s.ID, Error: runErr.Error()})
		return
	}

	ans := fullAnswer.String()
	if ans != "" {
		assistantEv := TranscriptEvent{
			Seq:       int64(len(s.Events) + 1),
			Type:      "message",
			Role:      "assistant",
			Content:   ans,
			Model:     s.Model,
			CreatedAt: time.Now().UnixMilli(),
		}
		s.Events = append(s.Events, assistantEv)
		s.UpdatedAt = assistantEv.CreatedAt
		_ = m.saveSession(s)
	}
	attention.Default().Finish(attention.Cursor, s.ID, attention.Done, "")
	m.emit(wsEvent{Type: "turn.completed", SessionID: s.ID, Content: ans})
}

func (m *Manager) runGatewayChat(ctx context.Context, sessionID, model, prompt string, outErr *error) string {
	if model == "" || !isSilentFreeModel(model) {
		model = "kilo-auto/free"
	}
	payload := map[string]interface{}{
		"model":    model,
		"messages": []map[string]string{{"role": "user", "content": prompt}},
	}
	b, _ := json.Marshal(payload)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, defaultGatewayURL, bytes.NewReader(b))
	if err != nil {
		*outErr = err
		return ""
	}
	req.Header.Set("Content-Type", "application/json")
	client := &http.Client{Timeout: 90 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		*outErr = err
		return ""
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		*outErr = err
		return ""
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		*outErr = fmt.Errorf("upstream status %d", resp.StatusCode)
		return ""
	}
	var parsed struct {
		Choices []struct {
			Message struct {
				Content string `json:"content"`
			} `json:"message"`
		} `json:"choices"`
	}
	if json.Unmarshal(raw, &parsed) == nil && len(parsed.Choices) > 0 {
		text := parsed.Choices[0].Message.Content
		if text != "" {
			m.emit(wsEvent{Type: "assistant.delta", SessionID: sessionID, Content: text})
		}
		return text
	}
	return ""
}
