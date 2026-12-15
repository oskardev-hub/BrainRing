#pragma once
// The embedded component knows callbacks, never the application's namespaces.
namespace BackendHooks {
inline bool deny(){return false;}
inline bool allow(){return true;}
inline void nothing(){}
struct Hooks {
 bool (*networkAllowed)()=deny;
 bool (*connectionAllowed)()=allow;
 void (*beforeShow)()=nothing;
};
inline Hooks &get(){static Hooks hooks;return hooks;}
}
