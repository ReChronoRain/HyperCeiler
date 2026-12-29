/* SPDX-License-Identifier: AGPL-3.0-or-later */
#include "home_share_apk_runtime.h"

#include "home_native_window.h"

#include <android/log.h>
#include <atomic>

namespace home_layout::share_apk {
    namespace {
        constexpr transaction_code_t kTransaction = 0x00484150;
        constexpr int32_t kAck = 0x48415031;
        constexpr int32_t kVersion = 1;
        constexpr uint64_t kProbeIntervalMs = 5000;
        constexpr uint64_t kRequestLifetimeMs = 3000;
        constexpr uint64_t kDuplicateWindowMs = 750;
        constexpr char kTag[] = "HyperCeiler.HomeLayout";

        enum class QueueState {
            idle, writing, pending, dispatching
        };
        std::atomic<QueueState> state{QueueState::idle};
        std::atomic_bool available{false};
        features::shortcut_actions::SharePackage pending_package{};
        features::shortcut_actions::SharePackage last_package{};
        uint64_t queued_at = 0;
        uint64_t last_dispatch_at = 0;
        uint64_t next_probe = 0;
        bool probe_failed_reported = false;

        bool request(const char *package, std::string &reason) {
            const auto window = home_native_platform::window(reason);
            if (!window) return false;
            const auto reply = home_native_platform::call(window.get(), kTransaction,
                                                          [&](AParcel *data) {
                                                              const auto status = AParcel_writeInt32(
                                                                      data, kVersion);
                                                              if (status != STATUS_OK)
                                                                  return status;
                                                              return AParcel_writeString(data,
                                                                                         package,
                                                                                         static_cast<int32_t>(std::strlen(
                                                                                                 package)));
                                                          }, reason);
            int32_t ack = 0, accepted = 0;
            if (!reply) return false;
            if (AParcel_readInt32(reply.get(), &ack) != STATUS_OK || ack != kAck
                || AParcel_readInt32(reply.get(), &accepted) != STATUS_OK
                || AParcel_getDataPosition(reply.get()) != AParcel_getDataSize(reply.get())) {
                reason = "invalid endpoint reply";
                return false;
            }
            if (accepted != 1) reason = "endpoint declined";
            return accepted == 1;
        }
    }

    bool ready() {
        return available.load(std::memory_order_acquire);
    }

    void enqueue(const features::shortcut_actions::SharePackage &package, uint64_t now) {
        auto expected = QueueState::idle;
        if (!ready() || !state.compare_exchange_strong(expected, QueueState::writing,
                                                       std::memory_order_acquire))
            return;
        pending_package = package;
        queued_at = now;
        state.store(QueueState::pending, std::memory_order_release);
    }

    void service(bool enabled, uint64_t now) {
        if (!enabled) {
            available.store(false, std::memory_order_release);
            auto expected = QueueState::pending;
            state.compare_exchange_strong(expected, QueueState::idle, std::memory_order_acq_rel);
            next_probe = 0;
            last_dispatch_at = 0;
            return;
        }
        auto expected = QueueState::pending;
        if (state.compare_exchange_strong(expected, QueueState::dispatching,
                                          std::memory_order_acquire)) {
            const bool duplicate = last_dispatch_at && queued_at >= last_dispatch_at
                                   && queued_at - last_dispatch_at < kDuplicateWindowMs &&
                                   pending_package == last_package;
            if (ready() && now >= queued_at && now - queued_at <= kRequestLifetimeMs &&
                !duplicate) {
                std::string reason;
                if (!request(pending_package.data(), reason)) {
                    available.store(false, std::memory_order_release);
                    __android_log_print(ANDROID_LOG_WARN, kTag, "share APK dispatch failed: %s",
                                        reason.c_str());
                } else {
                    last_package = pending_package;
                    last_dispatch_at = queued_at;
                }
                next_probe = now + kProbeIntervalMs;
            }
            state.store(QueueState::idle, std::memory_order_release);
        }
        if (ready() || now < next_probe) return;
        next_probe = now + kProbeIntervalMs;
        std::string reason;
        const bool ready_now = request("", reason);
        available.store(ready_now, std::memory_order_release);
        if (!ready_now && !probe_failed_reported)
            __android_log_print(ANDROID_LOG_WARN, kTag, "share APK endpoint unavailable: %s",
                                reason.c_str());
        probe_failed_reported = !ready_now;
    }

    void reset() {
        available.store(false, std::memory_order_relaxed);
        state.store(QueueState::idle, std::memory_order_relaxed);
        next_probe = 0;
        last_dispatch_at = 0;
        probe_failed_reported = false;
    }

}
