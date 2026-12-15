#include "ArenaTlsIdentity.h"
#include "../runtime/LampPin.h"
#include <Preferences.h>
#include <mbedtls/pk.h>
#include <mbedtls/platform_util.h>
#include <mbedtls/x509_crt.h>

namespace ArenaTlsIdentity {
namespace {
constexpr char Namespace[]="brtls";
constexpr char Entry[]="identity";
constexpr char Preamble[]="BR-TLS1\n";
constexpr size_t PrefixSize=sizeof(Preamble)-1;
constexpr size_t MaxCert=3072, MaxKey=1536, Header=4;
constexpr uint32_t ReceiveTimeout=5000;
size_t length(const uint8_t *data) { return data[0]+256u*data[1]; }

bool envelope(const uint8_t *data,size_t size,size_t &cert,size_t &key) {
  if (size < Header) return false;
  cert=length(data);
  key=length(data+2);
  return cert>1 && cert<=MaxCert && key>1 && key<=MaxKey &&
      size==Header+cert+key && data[Header+cert-1]==0 && data[size-1]==0 &&
      strlen(reinterpret_cast<const char *>(data+Header))==cert-1 &&
      strlen(reinterpret_cast<const char *>(data+Header+cert))==key-1;
}
bool save(const uint8_t *data,size_t size) {
  size_t certSize,keySize;
  if (!envelope(data,size,certSize,keySize)) return false;
  mbedtls_x509_crt cert;
  mbedtls_pk_context key;
  mbedtls_x509_crt_init(&cert);
  mbedtls_pk_init(&key);
  const bool matched=mbedtls_x509_crt_parse(&cert,data+Header,certSize)==0 &&
      mbedtls_pk_parse_key(&key,data+Header+certSize,keySize,nullptr,0)==0 &&
      mbedtls_pk_check_pair(&cert.pk,&key)==0;
  mbedtls_pk_free(&key);
  mbedtls_x509_crt_free(&cert);
  Preferences store;
  return matched && store.begin(Namespace,false) && store.putBytes(Entry,data,size)==size;
}

struct UsbFrame {
  TaskMemory::Buffer data;
  uint8_t sizes[Header];
  size_t prefix=0, sizesRead=0, used=0, total=0;
  uint32_t lastByte=0;
  void reset() {
    if (data) mbedtls_platform_zeroize(data.get(),used);
    data.reset();
    prefix=sizesRead=used=total=0;
  }
};
UsbFrame usb;
}
bool exists() {
  Preferences store;
  return store.begin(Namespace,true) && store.getBytesLength(Entry)>Header;
}
bool load(Identity &identity) {
  Preferences store;
  if (!store.begin(Namespace,true)) return false;
  const size_t size=store.getBytesLength(Entry);
  if (size<=Header || size>Header+MaxCert+MaxKey) return false;
  // NVS gets a buffer in internal RAM. The long-lived TLS inputs are ordinary
  // task data and can live in PSRAM after the read has finished.
  TaskMemory::Buffer nvs(static_cast<char *>(heap_caps_malloc(size,MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)));
  if (!nvs) return false;
  if (store.getBytes(Entry,nvs.get(),size)!=size) {
    mbedtls_platform_zeroize(nvs.get(),size);
    return false;
  }
  size_t cert,key;
  if (envelope(reinterpret_cast<const uint8_t *>(nvs.get()),size,cert,key)) {
    identity.bytes=TaskMemory::buffer(size);
    if (identity.bytes) {
      memcpy(identity.bytes.get(),nvs.get(),size);
      identity.certSize=cert;
      identity.keySize=key;
    }
  }
  mbedtls_platform_zeroize(nvs.get(),size);
  return bool(identity.bytes);
}

void pollUsb(bool idle) {
  if (usb.prefix && uint32_t(millis()-usb.lastByte)>=ReceiveTimeout) usb.reset();
  if (!idle) {
    if (usb.prefix) {
      usb.reset();
      Serial.println("BR-TLS BUSY");
    }
    return;
  }
  for (unsigned count=0;count<128 && Serial.available();++count) {
    const int input=Serial.read();
    if (input<0) return;
    const auto byte=uint8_t(input);
    usb.lastByte=millis();
    if (usb.prefix<PrefixSize) {
      LampPin::input(char(byte));
      usb.prefix=byte==uint8_t(Preamble[usb.prefix]) ? usb.prefix+1 : size_t(byte==uint8_t(Preamble[0]));
      continue;
    }
    if (usb.sizesRead<Header) {
      usb.sizes[usb.sizesRead++]=byte;
      if (usb.sizesRead<Header) continue;
      const size_t cert=length(usb.sizes), key=length(usb.sizes+2);
      if (cert>1 && cert<=MaxCert && key>1 && key<=MaxKey) {
        usb.total=Header+cert+key;
        // The provisioning buffer is passed directly to NVS.
        usb.data.reset(static_cast<char *>(heap_caps_malloc(usb.total,MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)));
      }
      if (!usb.data) {
        Serial.println("BR-TLS ERROR");
        usb.reset();
        continue;
      }
      memcpy(usb.data.get(),usb.sizes,Header);
      usb.used=Header;
      continue;
    }
    usb.data.get()[usb.used++]=char(byte);
    if (usb.used==usb.total) {
      const bool ok=save(reinterpret_cast<const uint8_t *>(usb.data.get()),usb.used);
      usb.reset();
      Serial.println(ok ? "BR-TLS OK REBOOT" : "BR-TLS ERROR");
      return;
    }
  }
}
}
