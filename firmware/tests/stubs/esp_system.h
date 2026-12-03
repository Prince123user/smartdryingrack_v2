#include "HardwareStubs.h"
#pragma once
enum esp_reset_reason_t { ESP_RST_UNKNOWN=0, ESP_RST_POWERON=1, ESP_RST_PANIC=4, ESP_RST_TASK_WDT=6, ESP_RST_BROWNOUT=9 };
inline esp_reset_reason_t fakeResetReason=ESP_RST_POWERON;
inline esp_reset_reason_t esp_reset_reason(){return fakeResetReason;}
#ifndef RTC_NOINIT_ATTR
#define RTC_NOINIT_ATTR
#endif
