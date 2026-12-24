// Size probe for a lamp recovery program. Not a product: it is never flashed.
#include <Arduino.h>
#include <esp_ota_ops.h>
#include <esp_partition.h>
#include <mbedtls/pk.h>
#include <mbedtls/sha256.h>
#include <Preferences.h>
static bool verify(const uint8_t *key,size_t kn,const uint8_t *digest,const uint8_t *sig,size_t sn){mbedtls_pk_context k;mbedtls_pk_init(&k);const bool ok=!mbedtls_pk_parse_public_key(&k,key,kn)&&!mbedtls_pk_verify(&k,MBEDTLS_MD_SHA256,digest,32,sig,sn);mbedtls_pk_free(&k);return ok;}
static uint8_t block[4096],digest[32],sig[80],key[91];
static mbedtls_sha256_context hash;static size_t at=0;static const esp_partition_t *app;
static void take(const uint8_t *d,size_t n){if(!(at%4096))esp_partition_erase_range(app,at,4096);esp_partition_write(app,at,d,n);mbedtls_sha256_update_ret(&hash,d,n);at+=n;}
static void finish(){mbedtls_sha256_finish_ret(&hash,digest);if(verify(key,sizeof key,digest,sig,sizeof sig)){esp_ota_set_boot_partition(app);esp_restart();}}
#ifdef UNPACK
#include <rom/miniz.h>
static tinfl_decompressor inflator;static uint8_t window_[32768];
void setup(){
  app=esp_partition_find_first(ESP_PARTITION_TYPE_APP,ESP_PARTITION_SUBTYPE_APP_OTA_0,nullptr);
  const esp_partition_t *stage=esp_partition_find_first(ESP_PARTITION_TYPE_DATA,ESP_PARTITION_SUBTYPE_ANY,"stage");if(!stage)return;
  mbedtls_sha256_init(&hash);mbedtls_sha256_starts_ret(&hash,0);tinfl_init(&inflator);size_t from=0,out=0;tinfl_status st;
  do{esp_partition_read(stage,from,block,sizeof block);size_t in=sizeof block,room=sizeof window_-out;
    st=tinfl_decompress(&inflator,block,&in,window_,window_+out,&room,TINFL_FLAG_PARSE_ZLIB_HEADER|TINFL_FLAG_HAS_MORE_INPUT);from+=in;take(window_+out,room);out=(out+room)&32767;
  }while(st>TINFL_STATUS_DONE);finish();
}
#else
#include <WiFi.h>
#include <WebServer.h>
#include <HTTPClient.h>
#ifdef TLS
#include <WiFiClientSecure.h>
static WiFiClientSecure client;
#else
static WiFiClient client;
#endif
static WebServer web(80);
#ifdef BLE
#include <NimBLEDevice.h>
#endif
void setup(){
  app=esp_partition_find_first(ESP_PARTITION_TYPE_APP,ESP_PARTITION_SUBTYPE_APP_OTA_0,nullptr);
  Preferences p;p.begin("wifi");String ssid=p.getString("s"),pass=p.getString("p"),url=p.getString("u");
#ifdef BLE
  NimBLEDevice::init("BrainRing-Recovery");auto *srv=NimBLEDevice::createServer();auto *svc=srv->createService("abcd");
  svc->createCharacteristic("1234",NIMBLE_PROPERTY::WRITE);svc->start();NimBLEDevice::startAdvertising();
#endif
  WiFi.mode(WIFI_AP_STA);WiFi.softAP("BrainRing-Recovery","12345678");WiFi.begin(ssid.c_str(),pass.c_str());
#ifdef TLS
  client.setCACert(p.getString("ca").c_str());
#endif
  mbedtls_sha256_init(&hash);mbedtls_sha256_starts_ret(&hash,0);
  web.on("/",[]{web.send(200,"text/html","<form method=post enctype=multipart/form-data><input type=file name=f><button>OK</button></form>");});
  web.on("/",HTTP_POST,[]{finish();web.send(200,"text/plain","ok");},[]{auto &u=web.upload();if(u.status==UPLOAD_FILE_WRITE)take(u.buf,u.currentSize);});
  web.begin();const uint32_t t=millis();while(WiFi.status()!=WL_CONNECTED&&millis()-t<20000)web.handleClient();
  HTTPClient h;if(h.begin(client,url)&&h.GET()==200){auto *s=h.getStreamPtr();while(h.connected()){int n=s->readBytes(block,sizeof block);if(n<=0)break;take(block,n);}finish();}
}
#endif
void loop(){
#ifndef UNPACK
  web.handleClient();
#endif
}
