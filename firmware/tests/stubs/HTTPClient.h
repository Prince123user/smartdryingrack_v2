#pragma once
#include "HardwareStubs.h"
// One canned response; tests set it and count requests.
inline int fakeHttpCode=200; inline String fakeHttpBody; inline std::vector<std::string> httpUrls;
class HTTPClient {
public:
  bool begin(WiFiClient&, const String& url){httpUrls.push_back(url.value);return true;}
  void setTimeout(int){} void setConnectTimeout(int){}
  int GET(){return fakeHttpCode;}
  String getString(){return fakeHttpBody;}
  void end(){}
};
