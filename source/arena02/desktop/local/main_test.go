package main

import (
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"path/filepath"
	"strings"
	"testing"
)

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
	for _, bad := range []string{"", "localhost", "127.0.0.1", "https://192.168.1.5", "http://"} {
		if _, err := normalizeLamp(bad); err == nil {
			t.Errorf("%q accepted", bad)
		}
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
