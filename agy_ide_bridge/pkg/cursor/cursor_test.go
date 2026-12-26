package cursor

import (
	"bytes"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestParseStreamLineExtractsAssistantToolsAndSession(t *testing.T) {
	line := `{"type":"assistant","session_id":"cur-123","message":{"content":[{"type":"text","text":"Hello Cursor"}]}}`
	td, _, _, _, _, sid, em := parseStreamLine(line)
	if td != "Hello Cursor" || sid != "cur-123" || em != "" {
		t.Fatalf("unexpected parse: td=%q sid=%q em=%q", td, sid, em)
	}

	toolLine := `{"type":"tool_call","subtype":"started","call_id":"c1","name":"read_file","arguments":{"path":"a.kt"}}`
	_, tn, ti, cid, ts, _, _ := parseStreamLine(toolLine)
	if tn != "read_file" || cid != "c1" || ts != "started" || ti == "" {
		t.Fatalf("unexpected tool parse: tn=%q cid=%q ts=%q ti=%q", tn, cid, ts, ti)
	}
}

func TestConfigSessionAndHttpHandlers(t *testing.T) {
	home := t.TempDir()
	mgr := NewManager(home, home, "")

	reqCfg := httptest.NewRequest(http.MethodPost, "/api/cursor/config", bytes.NewBufferString(`{"model":"gpt-5","api_key":"sk-test-cur"}`))
	recCfg := httptest.NewRecorder()
	mgr.ServeHTTP(recCfg, reqCfg)
	if recCfg.Code != http.StatusOK {
		t.Fatalf("config post failed: %d %s", recCfg.Code, recCfg.Body.String())
	}

	reqStatus := httptest.NewRequest(http.MethodGet, "/api/cursor/status", nil)
	recStatus := httptest.NewRecorder()
	mgr.ServeHTTP(recStatus, reqStatus)
	var st map[string]interface{}
	if err := json.Unmarshal(recStatus.Body.Bytes(), &st); err != nil {
		t.Fatal(err)
	}
	if st["has_key"] != true || st["model"] != "gpt-5" {
		t.Fatalf("unexpected status: %#v", st)
	}

	reqSess := httptest.NewRequest(http.MethodPost, "/api/cursor/sessions", bytes.NewBufferString(`{"title":"Check bug"}`))
	recSess := httptest.NewRecorder()
	mgr.ServeHTTP(recSess, reqSess)
	if recSess.Code != http.StatusOK {
		t.Fatalf("create session failed: %d", recSess.Code)
	}
	list := mgr.listSessions()
	if len(list) != 1 || list[0].Title != "Check bug" {
		t.Fatalf("unexpected sessions: %#v", list)
	}
}
