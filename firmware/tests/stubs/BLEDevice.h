#pragma once
#include "HardwareStubs.h"
constexpr uint16_t ESP_GATT_PERM_READ_ENC_MITM=1<<2, ESP_GATT_PERM_WRITE_ENC_MITM=1<<6;
constexpr uint8_t ESP_IO_CAP_OUT=0;
class BLECharacteristic;
struct BLECharacteristicCallbacks { virtual ~BLECharacteristicCallbacks()=default; virtual void onWrite(BLECharacteristic*){} };
struct BLEDescriptor { virtual ~BLEDescriptor()=default; };
struct BLE2902 : BLEDescriptor {};
class BLECharacteristic {
public:
  static const uint32_t PROPERTY_READ=1, PROPERTY_WRITE=2, PROPERTY_NOTIFY=4, PROPERTY_READ_AUTHEN=0, PROPERTY_WRITE_AUTHEN=0;
  std::string uuid; uint32_t properties=0; uint16_t permissions=0; String value; int notifications=0;
  BLECharacteristicCallbacks* callbacks=nullptr; std::vector<BLEDescriptor*> descriptors;
  void setAccessPermissions(uint16_t p){permissions=p;}
  void addDescriptor(BLEDescriptor* d){descriptors.push_back(d);}
  void setCallbacks(BLECharacteristicCallbacks* c){callbacks=c;}
  void setValue(const String& v){value=v;}
  String getValue() const {return value;}
  void notify(bool=true){notifications++;}
};
class BLEServer;
struct BLEServerCallbacks { virtual ~BLEServerCallbacks()=default; virtual void onConnect(BLEServer*){} virtual void onDisconnect(BLEServer*){} };
class BLEService {
public:
  std::map<std::string,BLECharacteristic*> characteristics; bool started=false;
  BLECharacteristic* createCharacteristic(const char* uuid,uint32_t props){auto* c=new BLECharacteristic(); c->uuid=uuid; c->properties=props; characteristics[uuid]=c; return c;}
  void start(){started=true;}
};
class BLEServer {
public:
  BLEServerCallbacks* callbacks=nullptr; BLEService* service=nullptr;
  void setCallbacks(BLEServerCallbacks* c){callbacks=c;}
  void advertiseOnDisconnect(bool){}
  BLEService* createService(const char*){service=new BLEService(); return service;}
};
struct BLEAdvertising { std::string serviceUuid; void addServiceUUID(const char* u){serviceUuid=u;} void setScanResponse(bool){} };
struct BLESecurity { static inline uint32_t passkey=0; static inline bool mitm=false;
  static uint32_t setPassKey(bool,uint32_t p){passkey=p; return p;} static void setCapability(uint8_t){}
  static void setAuthenticationMode(bool,bool m,bool){mitm=m;} };
struct BLEDevice {
  static inline std::string name; static inline BLEServer* server=nullptr; static inline BLEAdvertising advertising; static inline bool advertisingStarted=false;
  static bool init(String n){name=n.value; return true;}
  static int setMTU(uint16_t){return 0;}
  static BLEServer* createServer(){server=new BLEServer(); return server;}
  static BLEAdvertising* getAdvertising(){return &advertising;}
  static void startAdvertising(){advertisingStarted=true;}
};
