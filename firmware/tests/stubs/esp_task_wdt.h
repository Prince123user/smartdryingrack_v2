#pragma once
#include "HardwareStubs.h"
typedef int esp_err_t;
constexpr esp_err_t ESP_OK=0;
struct esp_task_wdt_config_t { uint32_t timeout_ms; uint32_t idle_core_mask; bool trigger_panic; };
inline uint32_t wdtTimeoutMs=0; inline bool wdtSubscribed=false; inline int wdtResets=0;
inline esp_err_t esp_task_wdt_reconfigure(const esp_task_wdt_config_t* c){wdtTimeoutMs=c->timeout_ms;return ESP_OK;}
inline esp_err_t esp_task_wdt_init(const esp_task_wdt_config_t* c){wdtTimeoutMs=c->timeout_ms;return ESP_OK;}
inline esp_err_t esp_task_wdt_add(void*){wdtSubscribed=true;return ESP_OK;}
inline esp_err_t esp_task_wdt_delete(void*){wdtSubscribed=false;return ESP_OK;}
inline esp_err_t esp_task_wdt_reset(){wdtResets++;return ESP_OK;}
