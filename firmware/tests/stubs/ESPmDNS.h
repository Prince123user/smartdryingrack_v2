#pragma once
#include "HardwareStubs.h"
struct MDNSClass {
  bool started=false, beginResult=true; std::string hostname, service; int port=0, ends=0;
  std::map<std::string,std::string> txt;
  bool begin(const char* name){hostname=name; started=beginResult; return beginResult;}
  void end(){started=false; ends++; txt.clear();}
  bool addService(const char* s,const char*,uint16_t p){service=s; port=p; return true;}
  int arduinoPort=0; bool arduinoAuth=false;
  void enableArduino(uint16_t p,bool auth){arduinoPort=p;arduinoAuth=auth;}
  bool addServiceTxt(const char*,const char*,const char* k,const char* v){txt[k]=v; return true;}
};
inline MDNSClass MDNS;
