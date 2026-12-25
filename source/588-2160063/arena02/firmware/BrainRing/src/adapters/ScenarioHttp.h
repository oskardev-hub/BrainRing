#pragma once
class AsyncWebServer;
namespace ScenarioHttp {
// blob: and 'unsafe-eval' are for AI-made games: their sandboxed frame inherits
// this policy, and 'unsafe-inline' already lets the pult's own pages run any script.
constexpr char Policy[]="default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; worker-src blob:; style-src 'self' 'unsafe-inline' blob:; img-src 'self' blob: data:; media-src 'self' blob: data:; font-src blob: data:; connect-src 'self' blob: data:; frame-src 'self' blob:; object-src blob:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
void install(AsyncWebServer &server);
}
