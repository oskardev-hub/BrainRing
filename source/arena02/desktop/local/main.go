// Bible Arena Local: the operator laptop's gateway to the lamp.
//
// Chrome lets a page place windows on other screens (Window Management API)
// only in a secure context. The lamp serves plain HTTP on the venue LAN, and
// HTTPS on the lamp is ruled out (no PSRAM, TLS needs ~40 KB heap per
// connection). http://localhost is a secure context by definition, so this
// program serves the lamp's own pages on http://localhost:8742 and forwards
// every request to the lamp. No certificate, no private key, no internet.
//
// It listens on the loopback interface only and accepts only Host headers of
// localhost, so other computers and DNS-rebinding pages cannot use it.
package main

import (
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"html"
	"io"
	"log"
	"net"
	"net/http"
	"net/http/httputil"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
)

const defaultPort = 8742

type gateway struct {
	mu        sync.RWMutex
	lamp      string // host[:port] of the lamp, empty until configured
	port      int
	cfgPath   string
	client    *http.Client
	allowLoop bool // tests only: the lamp simulator runs on 127.0.0.1
	stop      chan struct{}
}

func configPath() string {
	dir, err := os.UserConfigDir()
	if err != nil {
		dir = "."
	}
	return filepath.Join(dir, "BibleArena", "lamp.txt")
}

func (g *gateway) target() string { g.mu.RLock(); defer g.mu.RUnlock(); return g.lamp }

func (g *gateway) setTarget(addr string) error {
	g.mu.Lock()
	defer g.mu.Unlock()
	if err := os.MkdirAll(filepath.Dir(g.cfgPath), 0o755); err != nil {
		return err
	}
	f, err := os.CreateTemp(filepath.Dir(g.cfgPath), "lamp-*.tmp")
	if err != nil {
		return err
	}
	tmp := f.Name()
	defer os.Remove(tmp)
	if _, err = f.WriteString(addr + "\n"); err == nil {
		err = f.Sync()
	}
	closeErr := f.Close()
	if err != nil {
		return err
	}
	if closeErr != nil {
		return closeErr
	}
	if err = os.Rename(tmp, g.cfgPath); err != nil {
		return err
	}
	// A failed save must leave both the current destination and the previous
	// configuration intact. Publish only the successfully committed address.
	g.lamp = addr
	return nil
}

// normalizeLamp accepts "192.168.1.50", "http://192.168.1.50/arena", "brainring.local".
func (g *gateway) normalizeLamp(in string) (string, error) {
	addr, err := normalizeLamp(in)
	if err != nil && g.allowLoop {
		if u, e := url.Parse("http://" + strings.TrimPrefix(strings.TrimSpace(in), "http://")); e == nil && u.Host != "" {
			return u.Host, nil
		}
	}
	return addr, err
}

func normalizeLamp(in string) (string, error) {
	s := strings.TrimSpace(in)
	if s == "" {
		return "", errors.New("порожня адреса")
	}
	if !strings.Contains(s, "://") {
		s = "http://" + s
	}
	u, err := url.Parse(s)
	if err != nil || u.Host == "" || u.Scheme != "http" {
		return "", errors.New("потрібна адреса лампи, наприклад 192.168.1.50")
	}
	if u.User != nil {
		return "", errors.New("вкажіть адресу без логіна й пароля")
	}
	host := strings.TrimSuffix(strings.ToLower(u.Hostname()), ".")
	if host == "" {
		return "", errors.New("вкажіть IP-адресу або ім’я лампи перед портом")
	}
	ip := net.ParseIP(host)
	if host == "localhost" || (ip != nil && (ip.IsLoopback() || ip.IsUnspecified())) {
		return "", errors.New("це адреса цього комп’ютера, а не лампи")
	}
	if p := u.Port(); p != "" {
		n, err := strconv.Atoi(p)
		if err != nil || n < 1 || n > 65535 {
			return "", errors.New("порт має бути від 1 до 65535")
		}
	}
	return u.Host, nil
}

// probe checks that addr answers like a lamp with the operator API.
func (g *gateway) probe(ctx context.Context, addr string) error {
	req, _ := http.NewRequestWithContext(ctx, http.MethodGet, "http://"+addr+"/arena/api/v2/public", nil)
	resp, err := g.client.Do(req)
	if err != nil {
		return fmt.Errorf("лампа не відповідає: %v", err)
	}
	defer resp.Body.Close()
	var v struct {
		V int `json:"v"`
	}
	if resp.StatusCode != http.StatusOK || json.NewDecoder(io.LimitReader(resp.Body, 64<<10)).Decode(&v) != nil || v.V != 2 {
		return errors.New("за цією адресою не лампа Bible Arena з пультом (потрібна свіжа прошивка)")
	}
	return nil
}

func (g *gateway) localHost(host string) bool {
	h, p, err := net.SplitHostPort(host)
	if err != nil || p != fmt.Sprint(g.port) {
		return false
	}
	return h == "localhost" || h == "127.0.0.1" || h == "::1"
}

func (g *gateway) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	// DNS rebinding guard: a foreign page resolved to 127.0.0.1 still sends its own Host.
	if !g.localHost(r.Host) {
		http.Error(w, "forbidden host", http.StatusForbidden)
		return
	}
	// The helper removes Origin before forwarding to the lamp. Validate it
	// here for every mutation, including scenario imports and deletes, rather
	// than turning a cross-site request into a trusted same-origin one.
	if r.Method != http.MethodGet && r.Method != http.MethodHead && r.Method != http.MethodOptions && !sameOrigin(r, g) {
		http.Error(w, "forbidden origin", http.StatusForbidden)
		return
	}
	switch r.URL.Path {
	case "/local/stop":
		if r.Method != http.MethodPost {
			http.Error(w, "POST only", http.StatusMethodNotAllowed)
			return
		}
		page(w, http.StatusOK, "Зупинено", `<p>Bible Arena Local зупинено. Щоб знову відкрити пульт, запустіть програму ще раз.</p>`)
		select {
		case g.stop <- struct{}{}:
		default:
		}
		return
	case "/local/setup":
		g.setup(w, r)
		return
	case "/local/status":
		w.Header().Set("Content-Type", "application/json")
		w.Header().Set("Cache-Control", "no-store")
		json.NewEncoder(w).Encode(map[string]any{"lamp": g.target(), "version": 1, "app": "BibleArenaLocal"})
		return
	case "/":
		if g.target() == "" {
			http.Redirect(w, r, "/local/setup", http.StatusFound)
		} else {
			http.Redirect(w, r, "/arena", http.StatusFound)
		}
		return
	}
	lamp := g.target()
	if lamp == "" {
		if wantsHTML(r) {
			http.Redirect(w, r, "/local/setup", http.StatusFound)
		} else {
			jsonError(w, http.StatusBadGateway)
		}
		return
	}
	proxy := &httputil.ReverseProxy{
		Rewrite: func(pr *httputil.ProxyRequest) {
			pr.SetURL(&url.URL{Scheme: "http", Host: lamp})
			pr.Out.Host = lamp
			pr.Out.Header.Del("Origin")
			pr.Out.Header.Del("Referer")
		},
		Transport: g.client.Transport,
		ErrorHandler: func(w http.ResponseWriter, r *http.Request, err error) {
			if wantsHTML(r) {
				page(w, http.StatusBadGateway, "Лампа не відповідає",
					`<p>Адреса лампи: <b>`+html.EscapeString(lamp)+`</b>. Перевірте, що лампа увімкнена і цей комп’ютер у тій самій мережі.</p>
<p><a class="btn" href="">Спробувати ще раз</a> <a href="/local/setup">Змінити адресу лампи</a></p>`)
				return
			}
			jsonError(w, http.StatusBadGateway)
		},
	}
	proxy.ServeHTTP(w, r)
}

// A form on another website must not reconfigure or stop the helper.
func sameOrigin(r *http.Request, g *gateway) bool {
	if site := r.Header.Get("Sec-Fetch-Site"); site != "" && site != "same-origin" && site != "none" {
		return false
	}
	if o := r.Header.Get("Origin"); o != "" {
		u, err := url.Parse(o)
		return err == nil && u.Scheme == "http" && u.User == nil && u.Path == "" && u.RawQuery == "" &&
			g.localHost(u.Host) && strings.EqualFold(u.Host, r.Host)
	}
	return true
}

func wantsHTML(r *http.Request) bool {
	return r.Method == http.MethodGet && strings.Contains(r.Header.Get("Accept"), "text/html")
}

func jsonError(w http.ResponseWriter, code int) {
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(code)
	io.WriteString(w, `{"res":"network"}`)
}

func (g *gateway) setup(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodPost {
		w.Header().Set("Allow", "GET, POST")
		http.Error(w, "GET or POST only", http.StatusMethodNotAllowed)
		return
	}
	msg := ""
	value := g.target()
	if r.Method == http.MethodPost {
		r.Body = http.MaxBytesReader(w, r.Body, 4096)
		if err := r.ParseForm(); err != nil {
			http.Error(w, "invalid address form", http.StatusBadRequest)
			return
		}
		value = r.PostForm.Get("lamp")
		addr, err := g.normalizeLamp(value)
		if err == nil {
			ctx, cancel := context.WithTimeout(r.Context(), 4*time.Second)
			err = g.probe(ctx, addr)
			cancel()
		}
		if err == nil {
			if err = g.setTarget(addr); err == nil {
				http.Redirect(w, r, "/arena", http.StatusSeeOther)
				return
			}
		}
		msg = `<p class="err">` + html.EscapeString(err.Error()) + `</p>`
	}
	page(w, http.StatusOK, "Адреса лампи",
		`<p>Введіть адресу лампи з застосунку Bible Arena: <b>Налаштування → Wi‑Fi → Пульт на комп’ютері та екран залу</b> (наприклад <code>192.168.1.50</code>). Комп’ютер і лампа мають бути в одній мережі; інтернет не потрібен.</p>
<form method="post"><input name="lamp" autofocus placeholder="192.168.1.50" value="`+html.EscapeString(value)+`"><button>Підключити</button></form>`+msg+
			`<p style="margin-top:28px;font-size:14px">Bible Arena Local працює лише на цьому комп’ютері (http://localhost:`+fmt.Sprint(g.port)+`). Інші пристрої в мережі до нього не мають доступу.</p>
<form method="post" action="/local/stop" style="margin-top:6px"><button style="background:#ffffff14;color:#f4f1ea;border:1px solid #ffffff33">Зупинити помічник</button></form>`)
}

func page(w http.ResponseWriter, code int, title, body string) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'")
	w.WriteHeader(code)
	fmt.Fprintf(w, `<!doctype html><html lang="uk"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Bible Arena Local · %s</title>
<style>body{margin:0;min-height:100vh;display:grid;place-items:center;background:#05060f;color:#f4f1ea;font:16px/1.55 system-ui,sans-serif}
main{width:min(560px,92vw);padding:36px;border-radius:22px;background:#141834;border:1px solid #f2c46d44}
h1{margin:0 0 12px;font:700 26px Georgia,serif;color:#f2c46d;letter-spacing:.06em}p{color:#c9cae0}code,b{color:#fff}
form{display:flex;gap:10px;margin-top:18px}input{flex:1;padding:12px 14px;border-radius:12px;border:1px solid #363d6b;background:#070915;color:#f2c46d;font:600 18px ui-monospace,monospace}
button,.btn{padding:12px 18px;border-radius:12px;border:0;background:linear-gradient(135deg,#f6d07e,#e39a3a);color:#1d1204;font-weight:700;cursor:pointer;text-decoration:none}
a{color:#f2c46d}.err{color:#ffb4b4}</style><main><h1>BIBLE ARENA · %s</h1>%s</main></html>`, html.EscapeString(title), html.EscapeString(title), body)
}

// openChrome prefers Google Chrome, then Microsoft Edge (both Chromium: they
// support window placement), then the default browser.
func openChrome(u string) {
	var cmds [][]string
	switch runtime.GOOS {
	case "darwin":
		cmds = [][]string{{"open", "-a", "Google Chrome", u}, {"open", "-a", "Microsoft Edge", u}, {"open", u}}
	case "windows":
		for _, base := range []string{os.Getenv("ProgramFiles"), os.Getenv("ProgramFiles(x86)"), os.Getenv("LocalAppData")} {
			if base == "" {
				continue
			}
			for _, exe := range []string{`Google\Chrome\Application\chrome.exe`, `Microsoft\Edge\Application\msedge.exe`} {
				if p := filepath.Join(base, exe); fileExists(p) {
					cmds = append(cmds, []string{p, u})
				}
			}
		}
		cmds = append(cmds, []string{"rundll32", "url.dll,FileProtocolHandler", u})
	default:
		cmds = [][]string{{"google-chrome", u}, {"chromium", u}, {"xdg-open", u}}
	}
	for _, c := range cmds {
		cmd := exec.Command(c[0], c[1:]...)
		hideWindow(cmd)
		if cmd.Start() == nil {
			go cmd.Wait()
			return
		}
	}
}

func fileExists(p string) bool { st, err := os.Stat(p); return err == nil && !st.IsDir() }

// A busy port may belong to an unrelated or unresponsive application.
func existingHelper(client *http.Client, base string) bool {
	resp, err := client.Get(base + "local/status")
	if err != nil {
		return false
	}
	defer resp.Body.Close()
	var state struct {
		App     string  `json:"app"`
		Version int     `json:"version"`
		Lamp    *string `json:"lamp"`
	}
	if resp.StatusCode != http.StatusOK || json.NewDecoder(io.LimitReader(resp.Body, 4096)).Decode(&state) != nil {
		return false
	}
	// The published 1.0.1 helper has version/lamp but predates the app marker.
	return state.Version == 1 && state.Lamp != nil && (state.App == "" || state.App == "BibleArenaLocal")
}

// A saved address is the operator's choice just as much as -lamp is. Do not
// replace an unreachable selected lamp with a different mDNS device when the
// program starts again. Discovery only fills an empty configuration.
func (g *gateway) discover(ctx context.Context) {
	if g.target() != "" {
		return
	}
	if g.probe(ctx, "brainring.local") != nil {
		return
	}
	if err := g.setTarget("brainring.local"); err != nil {
		log.Printf("cannot save discovered lamp: %v", err)
	} else {
		log.Printf("lamp found as brainring.local")
	}
}

// fail tells the operator why the helper cannot start (there is no terminal).
func fail(format string, args ...any) {
	msg := fmt.Sprintf(format, args...)
	log.Print(msg)
	alert("Bible Arena Local", msg)
	os.Exit(1)
}

func main() {
	port := flag.Int("port", defaultPort, "local port")
	lampFlag := flag.String("lamp", "", "lamp address (overrides the saved one)")
	noBrowser := flag.Bool("no-browser", false, "do not open Chrome")
	allowLoop := flag.Bool("dev-loopback-lamp", false, "tests only: allow a lamp simulator on 127.0.0.1")
	flag.Parse()
	if *port < 1 || *port > 65535 {
		fail("Порт має бути від 1 до 65535.")
	}

	cfg := configPath()
	if f, err := os.OpenFile(filepath.Join(filepath.Dir(cfg), "local.log"), os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o644); err == nil {
		log.SetOutput(io.MultiWriter(os.Stderr, f))
	} else if os.MkdirAll(filepath.Dir(cfg), 0o755) == nil {
		if f, err := os.OpenFile(filepath.Join(filepath.Dir(cfg), "local.log"), os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o644); err == nil {
			log.SetOutput(io.MultiWriter(os.Stderr, f))
		}
	}
	u := fmt.Sprintf("http://localhost:%d/", *port)

	g := &gateway{port: *port, cfgPath: cfg, allowLoop: *allowLoop, stop: make(chan struct{}, 1), client: &http.Client{
		Transport: &http.Transport{
			Proxy:                 nil, // the lamp is on the LAN: never via a system proxy
			DialContext:           (&net.Dialer{Timeout: 3 * time.Second}).DialContext,
			ResponseHeaderTimeout: 6 * time.Second,
			MaxIdleConnsPerHost:   4,
			IdleConnTimeout:       20 * time.Second,
		},
	}}
	var listeners []net.Listener
	primary, bindErr := net.Listen("tcp", net.JoinHostPort("127.0.0.1", fmt.Sprint(*port)))
	if bindErr != nil {
		// Started twice (double click again): the first copy keeps working, just show the console.
		if existingHelper(&http.Client{Timeout: 2 * time.Second}, u) {
			log.Printf("already running on %s", u)
			if !*noBrowser {
				openChrome(u)
			}
			return
		}
		fail("Порт %d на цьому комп’ютері зайнятий іншою програмою. Закрийте її або перезавантажте комп’ютер і запустіть Bible Arena Local знову.", *port)
	}
	listeners = append(listeners, primary)
	if secondary, err := net.Listen("tcp", net.JoinHostPort("::1", fmt.Sprint(*port))); err == nil {
		listeners = append(listeners, secondary)
	} else if errors.Is(err, syscall.EADDRINUSE) {
		primary.Close()
		fail("Порт %d зайнятий на IPv6. Закрийте попередній помічник або програму, яка використовує цей порт.", *port)
	}
	// Bind before changing the shared configuration: a second launch must not
	// silently redirect the next startup while the original process keeps running.
	if *lampFlag != "" {
		addr, err := g.normalizeLamp(*lampFlag)
		if err != nil {
			fail("Адреса лампи: %v", err)
		}
		if err = g.setTarget(addr); err != nil {
			fail("Не вдалося зберегти адресу лампи: %v", err)
		}
	} else if b, err := os.ReadFile(g.cfgPath); err == nil {
		if addr, err := g.normalizeLamp(string(b)); err == nil {
			g.lamp = addr
		}
	}

	// The lamp announces itself as brainring.local over mDNS. Discovery fills
	// an empty setup; changing an established destination is an explicit action.
	srv := &http.Server{Handler: g, ReadHeaderTimeout: 10 * time.Second}
	for _, l := range listeners {
		go srv.Serve(l)
	}
	ctxDiscovery, cancelDiscovery := context.WithTimeout(context.Background(), 3*time.Second)
	g.discover(ctxDiscovery)
	cancelDiscovery()
	log.Printf("Bible Arena Local on %s, lamp %q", u, g.target())
	fmt.Println("Bible Arena Local працює:", u+"arena")
	if !*noBrowser {
		go func() { time.Sleep(300 * time.Millisecond); openChrome(u) }()
	}
	<-g.stop
	ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
	defer cancel()
	time.Sleep(200 * time.Millisecond) // let the "stopped" page reach the browser
	srv.Shutdown(ctx)
	log.Printf("stopped")
}
