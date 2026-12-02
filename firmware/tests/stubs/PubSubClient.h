#pragma once
#include "HardwareStubs.h"
#include <functional>
// In-memory broker: records publishes, lets tests deliver messages to subscriptions.
struct FakePublish { std::string topic, payload; bool retained; };
class PubSubClient {
public:
  static inline PubSubClient* instance=nullptr;
  std::string host, clientId, user, pass, willTopic, willMessage; uint16_t port=0; bool isConnected=false, connectResult=true;
  int connects=0; size_t bufferSize=256; std::vector<FakePublish> published; std::vector<std::string> subscriptions;
  std::function<void(char*, uint8_t*, unsigned int)> callback;
  PubSubClient(){instance=this;}
  explicit PubSubClient(WiFiClient&){instance=this;}
  void setClient(WiFiClient&){}
  PubSubClient& setServer(const char* h,uint16_t p){host=h;port=p;return *this;}
  PubSubClient& setCallback(std::function<void(char*, uint8_t*, unsigned int)> f){callback=f;return *this;}
  bool setBufferSize(uint16_t s){bufferSize=s;return true;}
  void setSocketTimeout(uint16_t){} void setKeepAlive(uint16_t){}
  bool connect(const char* id,const char* u,const char* p,const char* wt,uint8_t,bool,const char* wm){
    connects++; clientId=id; user=u?u:""; pass=p?p:""; willTopic=wt; willMessage=wm; isConnected=connectResult; return isConnected;}
  bool connected(){return isConnected;}
  void disconnect(){isConnected=false;}
  int state(){return isConnected?0:-2;}
  bool publish(const char* t,const char* m,bool r=false){if(std::strlen(m)+std::strlen(t)+8>bufferSize)return false;published.push_back({t,m,r});return true;}
  bool subscribe(const char* t){subscriptions.push_back(t);return true;}
  bool loop(){return isConnected;}
  void deliver(const std::string& topic,const std::string& payload){
    std::vector<char> t(topic.begin(),topic.end()); t.push_back(0);
    std::vector<uint8_t> p(payload.begin(),payload.end()); callback(t.data(),p.data(),p.size());}
  const FakePublish* last(const std::string& topic) const {for(auto it=published.rbegin();it!=published.rend();++it)if(it->topic==topic)return &*it;return nullptr;}
};
