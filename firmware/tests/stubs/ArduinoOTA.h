#pragma once
#include "HardwareStubs.h"
#include <functional>
typedef int ota_error_t;
struct ArduinoOTAClass {
  std::string hostname, password; bool begun=false, mdns=true; int handles=0;
  std::function<void()> start, end; std::function<void(ota_error_t)> error;
  ArduinoOTAClass& setHostname(const char* h){hostname=h;return *this;}
  ArduinoOTAClass& setPassword(const char* p){password=p;return *this;}
  ArduinoOTAClass& setMdnsEnabled(bool e){mdns=e;return *this;}
  ArduinoOTAClass& onStart(std::function<void()> f){start=f;return *this;}
  ArduinoOTAClass& onEnd(std::function<void()> f){end=f;return *this;}
  ArduinoOTAClass& onError(std::function<void(ota_error_t)> f){error=f;return *this;}
  void begin(){begun=true;} void handle(){handles++;}
};
inline ArduinoOTAClass ArduinoOTA;
