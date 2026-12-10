package main

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

type roundTripFunc func(*http.Request) (*http.Response, error)

func (f roundTripFunc) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

func newGateway(t *testing.T, lamp string) *gateway {
	return &gateway{port: 8742, cfgPath: filepath.Join(t.TempDir(), "lamp.txt"), lamp: lamp, allowLoop: true,
		stop: make(chan struct{}, 1), client: &http.Client{}}
}

func do(g *gateway, method, target, host string, hdr map[string]string, body string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, target, strings.NewReader(body))
	r.Host = host
	for k, v := range hdr {
		r.Header.Set(k, v)
	}
	w := httptest.NewRecorder()
	g.ServeHTTP(w, r)
	return w
}

func TestNormalizeLamp(t *testing.T) {
	for in, want := range map[string]string{
		"192.168.1.50": "192.168.1.50", " http://192.168.1.50/arena ": "192.168.1.50",
		"brainring.local": "brainring.local", "10.0.0.7:8080": "10.0.0.7:8080",
	} {
		if got, err := normalizeLamp(in); err != nil || got != want {
			t.Errorf("%q -> %q, %v", in, got, err)
		}
	}
	for _, bad := range []string{"", ":8742", "http://:8742/arena", "http://[]:8742", "localhost", "LOCALHOST.", "127.0.0.1", "[::ffff:127.0.0.1]", "0.0.0.0", "[::]", "https://192.168.1.5", "http://", "lamp.local:0", "lamp.local:65536", "http://user:secret@lamp.local"} {
		if _, err := normalizeLamp(bad); err == nil {
			t.Errorf("%q accepted", bad)
		}
	}
}

func TestTargetSaveFailurePreservesLiveAddress(t *testing.T) {
	g := newGateway(t, "192.168.1.10")
	if err := g.setTarget("192.168.1.20"); err != nil {
		t.Fatal(err)
	}
	b, err := os.ReadFile(g.cfgPath)
	if err != nil || string(b) != "192.168.1.20\n" || g.target() != "192.168.1.20" {
		t.Fatal("saved target not published")
	}
	// This reliably rejects rename even when tests run as root; chmod would not.
	bad := filepath.Join(t.TempDir(), "directory")
	if err := os.Mkdir(bad, 0700); err != nil {
		t.Fatal(err)
	}
	g.cfgPath = bad
	if err := g.setTarget("192.168.1.30"); err == nil {
		t.Fatal("directory target accepted")
	}
	if g.target() != "192.168.1.20" {
		t.Fatal("failed save silently changed live proxy destination")
	}
	left, _ := filepath.Glob(filepath.Join(filepath.Dir(bad), "lamp-*.tmp"))
	if len(left) != 0 {
		t.Fatal("failed save left temporary files", left)
	}
}

func TestDiscoveryPreservesSavedLamp(t *testing.T) {
	g := newGateway(t, "192.168.1.10")
	calls := 0
	g.client.Transport = roundTripFunc(func(r *http.Request) (*http.Response, error) {
		calls++
		if r.URL.Host != "brainring.local" {
			t.Fatal("unexpected discovery address", r.URL.Host)
		}
		return &http.Response{StatusCode: http.StatusOK, Body: io.NopCloser(strings.NewReader(`{"v":2}`)), Header: make(http.Header)}, nil
	})
	g.discover(context.Background())
	if calls != 0 || g.target() != "192.168.1.10" {
		t.Fatal("discovery changed or probed an explicitly saved destination")
	}
	g.lamp = ""
	g.discover(context.Background())
	if calls != 1 || g.target() != "brainring.local" {
		t.Fatal("empty setup did not discover the lamp")
	}
	stored, err := os.ReadFile(g.cfgPath)
	if err != nil || string(stored) != "brainring.local\n" {
		t.Fatal("discovered target not durably saved", err)
	}
}

func TestOccupiedPortIdentificationAndTimeout(t *testing.T) {
	for _, tc := range []struct {
		body string
		code int
		want bool
	}{
		{`{"version":1,"lamp":"","app":"BibleArenaLocal"}`, 200, true},
		{`{"version":1,"lamp":"192.168.1.5"}`, 200, true},
		{`<html>unrelated service</html>`, 200, false},
		{`{"version":1}`, 200, false},
		{`{"version":1,"lamp":"","app":"unrelated"}`, 200, false},
		{`{"version":1,"lamp":""}`, 500, false},
	} {
		s := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.WriteHeader(tc.code); io.WriteString(w, tc.body) }))
		if got := existingHelper(&http.Client{Timeout: time.Second}, s.URL+"/"); got != tc.want {
			t.Errorf("%s: %v", tc.body, got)
		}
		s.Close()
	}
	s := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { <-r.Context().Done() }))
	defer s.Close()
	if existingHelper(&http.Client{Timeout: 30 * time.Millisecond}, s.URL+"/") {
		t.Fatal("hung foreign service accepted")
	}
}

func TestProxyAndGuards(t *testing.T) {
	var seenHost, seenPath, seenToken string
	lamp := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		seenHost, seenPath, seenToken = r.Host, r.URL.RequestURI(), r.Header.Get("X-BR-Token")
		w.Header().Set("Content-Type", "application/json")
		io.WriteString(w, `{"v":2}`)
	}))
	defer lamp.Close()
	addr := strings.TrimPrefix(lamp.URL, "http://")
	g := newGateway(t, addr)

	w := do(g, "GET", "/arena/api/v2/public?x=1", "localhost:8742", nil, "")
	if w.Code != 200 || seenPath != "/arena/api/v2/public?x=1" || seenHost != addr {
		t.Fatalf("proxy: %d %q %q", w.Code, seenPath, seenHost)
	}
	do(g, "POST", "/arena/api/v2/cmd", "127.0.0.1:8742", map[string]string{"X-BR-Token": "abc", "X-BrainRing": "1"}, "op=open")
	if seenToken != "abc" {
		t.Fatal("operator token must reach the lamp")
	}
	// DNS rebinding: a foreign name resolved to 127.0.0.1 is refused.
	if w := do(g, "GET", "/arena", "evil.example:8742", nil, ""); w.Code != 403 {
		t.Fatalf("foreign host: %d", w.Code)
	}
	if w := do(g, "GET", "/arena", "localhost:9999", nil, ""); w.Code != 403 {
		t.Fatalf("wrong port: %d", w.Code)
	}
	// Another website cannot reconfigure or stop the helper.
	if w := do(g, "POST", "/local/setup", "localhost:8742", map[string]string{"Origin": "http://evil.example", "Content-Type": "application/x-www-form-urlencoded"}, "lamp=1.2.3.4"); w.Code != 403 {
		t.Fatalf("cross-site setup: %d", w.Code)
	}
	if w := do(g, "POST", "/local/stop", "localhost:8742", map[string]string{"Sec-Fetch-Site": "cross-site"}, ""); w.Code != 403 {
		t.Fatalf("cross-site stop: %d", w.Code)
	}
	if g.target() != addr {
		t.Fatal("target changed")
	}
	for _, method := range []string{http.MethodPost, http.MethodPut, http.MethodPatch, http.MethodDelete} {
		for _, origin := range []string{"http://evil.example", "https://localhost:8742", "http://127.0.0.1:8742"} {
			if w := do(g, method, "/arena/api/v2/scenario?id=test", "localhost:8742", map[string]string{"Origin": origin}, "{}"); w.Code != http.StatusForbidden {
				t.Fatalf("cross-origin %s reached lamp (%q): %d", method, origin, w.Code)
			}
		}
	}
	// Setup from the helper's own page probes the lamp and saves it.
	form := url.Values{"lamp": {lamp.URL}}.Encode()
	if w := do(g, "POST", "/local/setup", "localhost:8742", map[string]string{"Origin": "http://localhost:8742", "Content-Type": "application/x-www-form-urlencoded"}, form); w.Code != 303 {
		t.Fatalf("setup: %d %s", w.Code, w.Body.String())
	}
	// Own stop button works.
	if w := do(g, "POST", "/local/stop", "localhost:8742", map[string]string{"Sec-Fetch-Site": "same-origin", "Origin": "http://localhost:8742"}, ""); w.Code != 200 {
		t.Fatalf("stop: %d", w.Code)
	}
	select {
	case <-g.stop:
	default:
		t.Fatal("stop not signalled")
	}
}

func TestNoLampAndLampDown(t *testing.T) {
	g := newGateway(t, "")
	if w := do(g, "GET", "/arena", "localhost:8742", map[string]string{"Accept": "text/html"}, ""); w.Code != 302 || w.Header().Get("Location") != "/local/setup" {
		t.Fatalf("no lamp: %d %s", w.Code, w.Header().Get("Location"))
	}
	g.lamp = "127.0.0.1:1" // nothing listens there
	if w := do(g, "GET", "/arena/api/v2/state", "localhost:8742", nil, ""); w.Code != 502 || !strings.Contains(w.Body.String(), "network") {
		t.Fatalf("lamp down api: %d %s", w.Code, w.Body.String())
	}
	if w := do(g, "GET", "/arena", "localhost:8742", map[string]string{"Accept": "text/html"}, ""); w.Code != 502 || !strings.Contains(w.Body.String(), "Лампа не відповідає") {
		t.Fatalf("lamp down page: %d", w.Code)
	}
}
