/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once

#include "weather_snapshot.h"
#include <android/binder_ibinder.h>
#include <android/binder_parcel.h>
#include <android/binder_status.h>
#include <cstring>
#include <dlfcn.h>

namespace weather_transport {
// Keep transport, protocol and authorization separate. A successful transaction
// is never sufficient to use a setting; the cache still validates the full reply.
enum class Result {
    LookupMissing, ServiceNotReady, Descriptor, Prepare, Transact, Frame, Received
};

inline const char *stage(Result result) {
    switch (result) {
        case Result::LookupMissing: return "lookup";
        case Result::ServiceNotReady: return "window";
        case Result::Descriptor: return "descriptor";
        case Result::Prepare: return "prepare";
        case Result::Transact: return "transact";
        case Result::Frame: return "frame";
        case Result::Received: return "reply";
    }
    return "unknown";
}

inline bool associate(AIBinder *window) {
    static constexpr char descriptor[] = "android.view.IWindowManager";
    if (const auto *clazz = AIBinder_getClass(window)) {
        const char *name = AIBinder_Class_getDescriptor(clazz);
        return name != nullptr && std::strcmp(name, descriptor) == 0;
    }
    static const auto *type = AIBinder_Class_define(descriptor,
        [](void *) -> void * { return nullptr; }, [](void *) {},
        [](AIBinder *, transaction_code_t, const AParcel *, AParcel *) -> binder_status_t {
            return STATUS_UNKNOWN_TRANSACTION;
        });
    return type != nullptr && AIBinder_associateClass(window, type);
}

inline Result readReply(const AParcel *output, weather_snapshot::Words &words) {
    if (output == nullptr || AParcel_getDataSize(output) != weather_snapshot::kByteCount)
        return Result::Frame;
    // Java Parcel primitives align to four bytes, including the three longs.
    for (auto &word : words) {
        if (AParcel_readInt32(output, &word) != STATUS_OK) return Result::Frame;
    }
    return Result::Received;
}

using CheckService = AIBinder *(*)(const char *);

inline Result query(weather_snapshot::Words &words, CheckService service =
        reinterpret_cast<CheckService>(dlsym(RTLD_DEFAULT, "AServiceManager_checkService"))) {
    if (service == nullptr) return Result::LookupMissing;
    AIBinder *window = service("window");
    if (window == nullptr) return Result::ServiceNotReady;
    AParcel *input = nullptr, *output = nullptr;
    Result result = Result::Descriptor;
    if (associate(window)) {
        result = Result::Prepare;
        if (AIBinder_prepareTransaction(window, &input) == STATUS_OK && input != nullptr) {
            auto status = AIBinder_transact(window, weather_snapshot::kTransaction, &input, &output, 0);
            result = status == STATUS_OK ? readReply(output, words) : Result::Transact;
        }
    }
    if (input != nullptr) AParcel_delete(input);
    if (output != nullptr) AParcel_delete(output);
    AIBinder_decStrong(window);
    return result;
}

// A lookup before WMS publication is distinct from a rejected transaction.
// Retry the former only during the existing bounded startup loop. Never
// publish bytes from a failed, late or malformed transaction.
inline bool update(weather_snapshot::Cache &cache, Result result, const weather_snapshot::Words &words,
                   int64_t began, int64_t ended, bool stopped, bool startup) {
    if (stopped || began <= 0 || ended < began || ended - began >= weather_snapshot::kMaxLeaseNanos) {
        cache.revoke();
        return false;
    }
    if (result != Result::Received) {
        cache.revoke();
        return startup && result == Result::ServiceNotReady;
    }
    return cache.publish(words, ended) && words[1] == 0;
}
} // namespace weather_transport
