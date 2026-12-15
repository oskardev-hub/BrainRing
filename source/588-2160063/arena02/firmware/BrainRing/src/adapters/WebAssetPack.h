#pragma once
#include <stddef.h>
#include <stdint.h>
#include "../arena/ArenaAssets.h"
#include "../runtime/OperatorWeb.h"

namespace WebAssetPack {
constexpr char Route[]="/arena/og/api/webpack";
constexpr char Unavailable[]="<meta charset=utf-8><meta name=viewport content=width=device-width><meta http-equiv=refresh content=4><title>BrainRing</title><body style=\"font:17px/1.5 system-ui;background:#0b0c10;color:#eee;max-width:560px;margin:12vh auto;padding:0 20px\"><h2>Екрани турніру завантажуються</h2><p>Тримайте застосунок BrainRing відкритим на телефоні, підключеному до лампи й тієї ж Wi‑Fi мережі. Він сам передасть екрани в лампу, а ця сторінка оновиться автоматично.</p><a style=color:#ffb224 href=/arena?all>← Основний пульт</a>";
bool ready();
bool busy();
void begin();
bool work();
struct Content { const uint8_t *bytes; size_t length; };
Content content(const Arena::Asset &asset);
bool supportsSize(size_t length);
bool allowed(const char *token, bool marker, OperatorWeb::Peer peer, const char *origin, const char *host);
int accept(const char *bytes, size_t length);
constexpr size_t StatusCapacity=128;
// client: 0 legacy (length only), 2 Android 537 (v=2), 3 current Android (v=2&p=3).
int statusClient(const char *version, const char *pack);
size_t statusJson(char *out, size_t capacity, int client);
}
