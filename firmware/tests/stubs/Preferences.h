#pragma once
#include "HardwareStubs.h"
// In-memory flash: survives Preferences.end()/begin() like NVS, until the test clears it.
inline std::map<std::string,std::map<std::string,std::string>> fakeNvs;
class Preferences {
  std::string ns; bool readOnly=false;
public:
  bool begin(const char* name,bool ro=false){ns=name; readOnly=ro; return true;}
  void end(){}
  String getString(const char* key,String fallback=String()){auto& m=fakeNvs[ns]; auto it=m.find(key); return it==m.end()?fallback:String(it->second);}
  size_t putString(const char* key,String value){if(readOnly)return 0; fakeNvs[ns][key]=value.value; return value.length();}
  float getFloat(const char* key,float fallback){auto& m=fakeNvs[ns]; auto it=m.find(key); return it==m.end()?fallback:std::stof(it->second);}
  size_t putFloat(const char* key,float value){if(readOnly)return 0; fakeNvs[ns][key]=std::to_string(value); return 4;}
  uint32_t getUInt(const char* key,uint32_t fallback){auto& m=fakeNvs[ns]; auto it=m.find(key); return it==m.end()?fallback:std::stoul(it->second);}
  size_t putUInt(const char* key,uint32_t value){if(readOnly)return 0; fakeNvs[ns][key]=std::to_string(value); return 4;}
  bool remove(const char* key){if(readOnly)return false; return fakeNvs[ns].erase(key)>0;}
  bool getBool(const char* key,bool fallback){auto& m=fakeNvs[ns]; auto it=m.find(key); return it==m.end()?fallback:it->second=="1";}
  size_t putBool(const char* key,bool value){if(readOnly)return 0; fakeNvs[ns][key]=value?"1":"0"; return 1;}
};
