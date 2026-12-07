/* SPDX-License-Identifier: AGPL-3.0-or-later */
#include "home_native_glass_probe.h"
#if defined(__ANDROID__) && !defined(HYPERCEILER_HYOS_BACKEND)
#include "home_native_glass_client.h"
#include "home_dock_config.h"
#include <android/log.h>
#include <android/surface_control.h>
#include <future>
#include <unistd.h>

void hc_native_glass_probe(void* context,const home_dock::Config& appearance) {
    const auto report=[](const char* stage) {
        __android_log_print(ANDROID_LOG_INFO,"HyperCeiler.HomeConfig","native app glass probe: %s",stage);
    };
    std::string reason;
    auto client=home_native_glass::Client::open(context,reason);
    if(!client){report(reason.c_str());return;}
    const auto viewport=client->viewport(reason);if(!viewport){report(reason.c_str());return;}
    const bool dark=appearance.night==2||(appearance.night==0&&(viewport->ui_mode&0x30u)==0x20u);
    auto bounds=home_dock::layout(viewport->width,viewport->height,viewport->density,
        appearance.height,appearance.margin,appearance.bottom,appearance.radius);
    if(!bounds){report("configured Dock geometry unavailable");return;}
    __android_log_print(ANDROID_LOG_INFO,"HyperCeiler.HomeConfig",
        "native app glass probe: Context metrics width=%d height=%d density=%.6f, SDK-owned snapshot",
        viewport->width,viewport->height,viewport->density);
    __android_log_print(ANDROID_LOG_INFO,"HyperCeiler.HomeConfig",
        "native app glass probe: appearance enabled=%d mode=%d, configured bounds=%d,%d %dx%d radius=%.3f, hidden material test only",
        appearance.enabled,appearance.mode,bounds->x,bounds->y,bounds->width,bounds->height,bounds->radius);
    auto host=client->create(*bounds,dark,reason);
    if(!host||!host->valid()){report(reason.empty()?"host not valid":reason.c_str());return;}
    report("frameCommitted=true, surfaceControlTransferred=true, rendererLifetimeValid=true, owned native client lease");
    auto* parent=host->parent();auto* glass=host->surface();
    if(!parent||!glass){report("borrowed native surface unavailable");return;}
    struct Layer {
        ASurfaceControl* object;ASurfaceControl* glass;
        ~Layer() {
            if(!object)return;
            if(auto* detach=ASurfaceTransaction_create()) {
                ASurfaceTransaction_setVisibility(detach,glass,ASURFACE_TRANSACTION_VISIBILITY_HIDE);
                ASurfaceTransaction_reparent(detach,glass,nullptr);
                ASurfaceTransaction_reparent(detach,object,nullptr);
                ASurfaceTransaction_apply(detach);ASurfaceTransaction_delete(detach);
            }
            ASurfaceControl_release(object);
        }
    } layer{ASurfaceControl_create(parent,("HC-GlassProbe-"+std::to_string(getpid())).c_str()),glass};
    if(!layer.object){report("native child-layer creation declined");return;}
    std::unique_ptr<ASurfaceTransaction,decltype(&ASurfaceTransaction_delete)> transaction(
        ASurfaceTransaction_create(),ASurfaceTransaction_delete);
    if(!transaction){report("native transaction unavailable");return;}
    ASurfaceTransaction_setVisibility(transaction.get(),layer.object,ASURFACE_TRANSACTION_VISIBILITY_HIDE);
    ASurfaceTransaction_setPosition(transaction.get(),layer.object,static_cast<float>(bounds->x),static_cast<float>(bounds->y));
    ASurfaceTransaction_setVisibility(transaction.get(),glass,ASURFACE_TRANSACTION_VISIBILITY_HIDE);
    ASurfaceTransaction_reparent(transaction.get(),glass,layer.object);
    auto* pending=new std::promise<void>();auto committed=pending->get_future();
    ASurfaceTransaction_setOnCommit(transaction.get(),pending,[](void* value,ASurfaceTransactionStats*) {
        // The platform owns this context, including callbacks after timeout.
        std::unique_ptr<std::promise<void>> signal(static_cast<std::promise<void>*>(value));signal->set_value();
    });
    ASurfaceTransaction_apply(transaction.get());
    if(committed.wait_for(std::chrono::seconds(3))!=std::future_status::ready) {
        report("mainLayerValid=true, nativeChildCreated=true, hidden transaction not confirmed before timeout");return;
    }
    report("mainLayerValid=true, nativeChildCreated=true, hiddenTransactionCommitted=true");
}
#else
void hc_native_glass_probe(void*,const home_dock::Config&){}
#endif
