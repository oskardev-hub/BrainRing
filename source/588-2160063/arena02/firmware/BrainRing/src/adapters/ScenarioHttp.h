#pragma once
class AsyncWebServer;
namespace ScenarioHttp {
constexpr char Policy[]="default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'self' 'unsafe-inline'; img-src 'self' blob: data:; media-src 'self' blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
void install(AsyncWebServer &server);
}
