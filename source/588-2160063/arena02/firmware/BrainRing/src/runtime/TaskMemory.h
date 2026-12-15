#pragma once
#ifdef ARDUINO
#include <esp_heap_caps.h>
#endif
#include <cstdlib>
#include <memory>
#include <new>
#include <utility>

// For data used by ordinary tasks only. Keep IRAM, DMA, task stacks and flash
// I/O buffers on their existing internal-memory paths.
namespace TaskMemory {
inline void *allocate(size_t bytes) {
#ifdef ARDUINO
  void *external=heap_caps_malloc(bytes,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
  return external ? external : heap_caps_malloc(bytes,MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT);
#else
  return std::malloc(bytes);
#endif
}
struct Free {
  void operator()(void *p) const { std::free(p); }
};
using Buffer=std::unique_ptr<char,Free>;
inline Buffer buffer(size_t bytes) { return Buffer(static_cast<char *>(allocate(bytes))); }
inline void *allocateInternal(size_t bytes) {
#ifdef ARDUINO
  return heap_caps_malloc(bytes,MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT);
#else
  return std::malloc(bytes);
#endif
}
inline Buffer internalBuffer(size_t bytes) { return Buffer(static_cast<char *>(allocateInternal(bytes))); }

template<class T> struct Destroy {
  void operator()(T *p) const { p->~T(); std::free(p); }
};
template<class T> using Object=std::unique_ptr<T,Destroy<T>>;
template<class T,class... Args> Object<T> make(Args&&... args) {
  void *storage=allocate(sizeof(T));
  return Object<T>(storage ? new (storage) T(std::forward<Args>(args)...) : nullptr);
}
template<class T> Object<T> makeInternal() {
  void *storage=allocateInternal(sizeof(T));
  return Object<T>(storage ? new (storage) T() : nullptr);
}
}
