package io.github.baishangui.thunder;

import android.view.View;
import android.view.ViewOutlineProvider;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** C17 plugin hooks are registered in the plugin's actual ClassLoader before it creates views. */
final class CloudHook {
    private static final String BASE="com.oplus.systemui.plugins.seedling.";
    static final String R8="com.oplus.systemui.plugins.r8.";
    private static final String OVERLAY=BASE+"card.ui.view.CardGradientOverlayView";
    private static final String LEGACY_OUTLINE="com.oplus.systemui.plugins.common.util.j";
    private static final String HIDDEN_CARD="thunder.cloud-hidden-background";
    private static final Map<ClassLoader,Boolean> installed=Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Integer> geometryRead=ThreadLocal.withInitial(() -> 0);
    private static final Map<View,Boolean> outlines=Collections.synchronizedMap(new WeakHashMap<>());
    static boolean readingNativeCorners(){return geometryRead.get()>0;}
    static void beginNativeCorners(){geometryRead.set(geometryRead.get()+1);}
    static void endNativeCorners(){int depth=geometryRead.get()-1;if(depth<=0)geometryRead.remove();else geometryRead.set(depth);}
    private record NativeOutline(ViewOutlineProvider provider,boolean clip) { }
    private static final Map<View,NativeOutline> fallbackOutlines=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View,SharedBackground> shared=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<View,CapsuleState> capsules=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Drawable,java.lang.ref.WeakReference<View>> gradients=Collections.synchronizedMap(new WeakHashMap<>());
    private static final View.OnLayoutChangeListener capsuleGeometry=(view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
        if(right-left==oldRight-oldLeft&&bottom-top==oldBottom-oldTop)return;
        HookConfig config=ShadeHook.snapshot();CapsuleState state=capsules.get(view);
        if(state!=null&&config.enabled&&config.scopedCloud("cloud"))try {
            applyCapsuleCorners(view,config.cloudArea,state.manager);
        } catch(Throwable error) {
            ShadeHook.frameworkFailure("cloud-capsule-layout",error);
            try {releaseCapsule(view);}catch(Throwable restore){ShadeHook.frameworkFailure("cloud-capsule-restore",restore);}
        }
    };
    private static final class SharedBackground {
        final Object factory;
        final java.lang.ref.WeakReference<Object> manager,overlay;
        SharedBackground(Object factory,Object manager,Object overlay){
            this.factory=factory;this.manager=new java.lang.ref.WeakReference<>(manager);
            this.overlay=new java.lang.ref.WeakReference<>(overlay);
        }
    }
    private static final class CapsuleState {
        final Drawable background,foreground;
        final java.util.ArrayList<Runnable> restore=new java.util.ArrayList<>();
        final ViewOutlineProvider outline;
        final boolean clip;
        Object manager;
        HookConfig applied;
        CapsuleState(View view) {
            background=view.getBackground();foreground=view.getForeground();
            outline=view.getOutlineProvider();clip=view.getClipToOutline();
            remember(background,restore);remember(foreground,restore);
        }
    }
    private static final View.OnAttachStateChangeListener miniAttachment=new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View view){
            try{applyCapsule(view,trackCapsule(view),ShadeHook.snapshot());}
            catch(Throwable error){ShadeHook.frameworkFailure("cloud-mini-attach",error);}
        }
        @Override public void onViewDetachedFromWindow(View view){
            try{releaseCapsule(view);}
            catch(Throwable error){ShadeHook.frameworkFailure("cloud-mini-detach",error);}
        }
    };
    private static CapsuleState trackCapsule(View view) {
        CapsuleState state=capsules.get(view);
        if(state==null){state=new CapsuleState(view);capsules.put(view,state);view.addOnLayoutChangeListener(capsuleGeometry);}
        return state;
    }
    private static void releaseCapsule(View view) {
        CapsuleState state=capsules.remove(view);view.removeOnLayoutChangeListener(capsuleGeometry);
        if(state!=null){view.setBackground(state.background);for(Runnable reset:state.restore)reset.run();
            view.setOutlineProvider(state.outline);view.setClipToOutline(state.clip);}
    }
    static void watch(ClassLoader host) {
        bind(host,"loader-create", () -> Api102Runtime.findAndHookMethod("com.android.systemui.shared.plugins.PluginInstance$PluginFactory",host,
            "createClassLoader",new HookCallback() {
                @Override protected void afterHookedMethod(Param p) {
                    if(p.hasThrowable()||!(p.getResult() instanceof ClassLoader))return;
                    if(isCloudFactory(p.thisObject))install((ClassLoader)p.getResult());
                }
            }));
        // Firmware can reuse getCacheClassLoader(), bypassing createClassLoader().
        // PluginContextWrapper exposes that exact loader before plugin views inflate.
        bind(host,"loader-context", () -> Api102Runtime.findAndHookMethod("com.android.systemui.shared.plugins.PluginInstance$PluginFactory",host,
            "createPluginContext",new HookCallback() {
                @Override protected void afterHookedMethod(Param p) {
                    if(p.hasThrowable()||!(p.getResult() instanceof Context))return;
                    if(isCloudFactory(p.thisObject))install(((Context)p.getResult()).getClassLoader());
                }
            }));
        Api102Runtime.deoptimizeCallers(Reflect.findClass("com.android.systemui.shared.plugins.PluginInstance$PluginFactory",host),"createPlugin","createPluginContext");
    }
    private static boolean isCloudFactory(Object factory) {
        Object app=Reflect.getObjectField(factory,"pluginAppInfo");
        return app!=null&&"com.oplus.systemui.plugins".equals(Reflect.getObjectField(app,"packageName"));
    }
    static synchronized void install(ClassLoader loader) {
        if(installed.containsKey(loader))return;
        // Do not mark an unrelated/host loader as installed after failed resolution.
        Reflect.findClass(BASE+"capsule.ui.view.CapsuleContainer",loader);
        boolean modern=Reflect.hasClass(OVERLAY,loader);
        String outlineClass=modern?R8+"bg1":LEGACY_OUTLINE;
        String outlineUtil=modern?R8+"cg1":"com.oplus.systemui.plugins.common.util.k";
        String managerField=modern?"d":"c";
        if(modern){
            Reflect.findClass(outlineClass,loader);
            Reflect.findClass(outlineUtil,loader);
            Reflect.findClass(R8+"tj",loader);
        }
        installed.put(loader,modern);
        CloudMorphHook.install(loader,modern);
        CloudSdkHook.watch(loader);
        CloudTemplateHook.install(loader,modern);
        if(!modern)bind(loader,"corner-config",() -> {
            final java.lang.reflect.Field companionField;
            try {companionField=Reflect.findClass(BASE+"plugin.ContextHandler",loader).getField("Companion");}
            catch(ReflectiveOperationException error){throw new IllegalStateException("Plugin context unavailable",error);}
            // Parent outlines, animated bounds and the gradient all consume this Triple.
            // Smooth2 reads a different system dimension, so resource overrides alone miss it.
            Api102Runtime.findAndHookMethod(BASE+"util.c",loader,"f",new HookCallback() {
                @Override protected void beforeHookedMethod(Param p) {beginNativeCorners();}
                @Override protected void afterHookedMethod(Param p) throws Throwable {
                    endNativeCorners();
                    if(p.hasThrowable()||p.getResult()==null||readingNativeCorners())return;
                    HookConfig c=ShadeHook.snapshot();if(c.styleData.containsKey("style_cloud")||!c.enabled||!c.cloud||!c.cloudCardArea.cornerEnabled)return;
                    Object context=Reflect.callMethod(Reflect.callMethod(companionField.get(null),"getInstance"),"getPluginCtx");
                    if(!(context instanceof Context))return;
                    float radius=c.cloudCardArea.corner*((Context)context).getResources().getDisplayMetrics().density;
                    p.setResult(cornerConfig(p.getResult(),radius));
                    ShadeHook.resourceHit("cloud-corner-config");
                }
            });
        });
        bind(loader,"cached-outline",() -> Api102Runtime.findAndHookMethod(outlineClass,loader,"getOutline",View.class,Outline.class,new HookCallback() {
            @Override protected void beforeHookedMethod(Param p) {
                if(!(p.args[0] instanceof View))return;
                View view=(View)p.args[0];
                if(CloudMorphHook.ownsOutline(view.getOutlineProvider()))return;
                boolean page=CloudTemplateHook.pageSurface(view);
                if(CloudLockHook.inNativeCapsule(view)) {
                    if(page)CloudTemplateHook.pageRadius(view); // Restore a reused expanded foreground on its first mini-card outline.
                    return;
                }
                if(!cardSurface(view)&&!page)return;
                outlines.put(view,true);
                Object saved=Reflect.getObjectField(p.thisObject,"b");
                Object nativeCorners=nativeCorners(saved);
                HookConfig c=ShadeHook.snapshot();HookConfig.Area area=cardArea(view,c);
                Object scaleValue=Reflect.getAdditionalInstanceField(p.thisObject,"thunder.cloud-corner-scale");
                float scale=scaleValue instanceof Number?((Number)scaleValue).floatValue():1f;
                Float radius=page?CloudTemplateHook.pageRadius(view):
                    c.enabled&&c.cloud&&area.cornerEnabled?area.corner*view.getResources().getDisplayMetrics().density:null;
                Object corners=radius!=null?cornerConfig(nativeCorners,radius*scale):nativeCorners;
                p.setObjectExtra("corners",saved);Reflect.setObjectField(p.thisObject,"b",corners);
            }
            @Override protected void afterHookedMethod(Param p) {
                Object corners=p.getObjectExtra("corners");if(corners!=null)Reflect.setObjectField(p.thisObject,"b",corners);
            }
        }));
        // k.c creates a NEW Triple and divides radius by animation scale. Preserve
        // both its native baseline and scale; overwriting getOutline with raw dp
        // breaks animated clipping and loses the baseline when custom corners stop.
        bind(loader,"outline-scale",() -> Api102Runtime.findAndHookMethod(outlineUtil,loader,"c",
            View.class,android.graphics.Rect.class,float.class,"kotlin.Triple",int.class,new HookCallback() {
                @Override protected void afterHookedMethod(Param p) {
                    if(p.hasThrowable()||!(p.args[0] instanceof View))return;
                    View view=(View)p.args[0];Object provider=view.getOutlineProvider();
                    if(provider==null||!provider.getClass().getName().equals(outlineClass))return;
                    float scale=((Number)p.args[2]).floatValue();
                    if((((Number)p.args[4]).intValue()&8)!=0||scale<=0f)scale=1f;
                    Object nativeConfig=nativeCorners(p.args[3]);
                    Object baseline=Reflect.newInstance(nativeConfig.getClass(),Reflect.callMethod(nativeConfig,"d"),
                        ((Number)Reflect.callMethod(nativeConfig,"e")).floatValue()/scale,Reflect.callMethod(nativeConfig,"f"));
                    Reflect.setObjectField(provider,"b",baseline);
                    Reflect.setAdditionalInstanceField(provider,"thunder.cloud-corner-scale",1f/scale);
                }
            }));
        String pressClass=modern?R8+"rg1":BASE+"card.ui.view.k";
        bind(loader,"press-corners",() -> Api102Runtime.findAndHookMethod(pressClass,loader,"b",
            android.graphics.Canvas.class,int.class,int.class,new HookCallback() {
                @Override protected void beforeHookedMethod(Param p) {
                    Object saved=Reflect.getObjectField(p.thisObject,"b");
                    if(saved==null)return;
                    p.setObjectExtra("corners",saved);
                    HookConfig c=ShadeHook.snapshot();Object value=nativeCorners(saved);
                    if(!c.styleData.containsKey("style_cloud")&&c.enabled&&c.cloud&&c.cloudCardArea.cornerEnabled)value=cornerConfig(value,
                        c.cloudCardArea.corner*android.content.res.Resources.getSystem().getDisplayMetrics().density);
                    Reflect.setObjectField(p.thisObject,"b",value);
                    ShadeHook.resourceHit("cloud-press-corners");
                }
                @Override protected void afterHookedMethod(Param p) {
                    Object saved=p.getObjectExtra("corners");if(saved!=null)Reflect.setObjectField(p.thisObject,"b",saved);
                }
            }));
        // C17 BackgroundUtils is also called by InstantContainer for lock-screen content,
        // including its deferred layout path. Apply after every background recreation.
        HookCallback backgroundCallback=new HookCallback() {
                @Override protected void beforeHookedMethod(Param p) {
                    if(p.args[0] instanceof View) {
                        View view=(View)p.args[0];
                        if(CloudMorphHook.ownsOutline(view.getOutlineProvider())){p.setObjectExtra("morph",true);return;}
                        restoreFallbackOutline(view);
                        if(CloudLockHook.inNativeCapsule(view)){beginNativeCorners();p.setObjectExtra("native-capsule",true);}
                    }
                }
                @Override protected void afterHookedMethod(Param p) {
                    if(Boolean.TRUE.equals(p.getObjectExtra("native-capsule")))endNativeCorners();
                    if(p.hasThrowable()||p.getObjectExtra("morph")!=null||!(p.args[0] instanceof View))return;
                    View view=(View)p.args[0];Object manager=p.args[1];
                    View overlay=modern?(View)p.args[2]:null;
                    shared.put(view,new SharedBackground(p.thisObject,manager,overlay));
                    HookConfig c=ShadeHook.snapshot();if(!c.enabled||!c.cloud)return;
                    applyCardLayers(view,manager,overlay,cardArea(view,c));
                    ShadeHook.resourceHit("cloud-shared-background");
                }
            };
        bind(loader,"shared-background",() -> {
            if(modern)Api102Runtime.findAndHookMethod(R8+"t41",loader,"l",View.class,"com.oplus.view.ViewRootManager",OVERLAY,backgroundCallback);
            else Api102Runtime.findAndHookMethod("com.heytap.log.nx.obus.a",loader,"b",View.class,"com.oplus.view.ViewRootManager",backgroundCallback);
        });
        bind(loader,"capsule-height",() -> Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleContainer",loader,"getDefaultMaxHeight",new HookCallback() {
            @Override protected void afterHookedMethod(Param p) {
                HookConfig c=ShadeHook.snapshot();if(p.hasThrowable()||!c.enabled||!c.cloud||!c.cloudHeightEnabled)return;
                p.setResult(Math.round(c.cloudHeight*((View)p.thisObject).getResources().getDisplayMetrics().density));
                ShadeHook.observed("cloud-height",c.cloudHeight+"dp");
            }
        }));
        for(String method:new String[]{"onFinishInflate","onAttachedToWindow"})bind(loader,"capsule-"+method,() ->
            Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleView",loader,method,new HookCallback() {
                @Override protected void afterHookedMethod(Param p) {
                    if(p.hasThrowable())return;
                    View view=(View)p.thisObject;
                    CapsuleState state=trackCapsule(view);
                    if("onFinishInflate".equals(method)) {
                        HookConfig c=ShadeHook.snapshot();if(c.enabled&&c.scopedCloud("cloud"))applyCapsuleCorners(view,c.cloudArea,null);
                    } else applyCapsule(view,state,ShadeHook.snapshot());
                }
            }));
        bind(loader,"capsule-detach",() -> Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleView",loader,"onDetachedFromWindow",new HookCallback() {
            @Override protected void afterHookedMethod(Param p) {
                releaseCapsule((View)p.thisObject);
            }
        }));
        // Multi-service mini is a FrameLayout with its own fixed G2 XML fill,
        // so CapsuleView lifecycle hooks never reach it. Track that actual view
        // even when the independent animation surface is disabled.
        bind(loader,"mini-capsule",() -> Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleContainer",loader,"onFinishInflate",new HookCallback() {
            @Override protected void afterHookedMethod(Param p) {
                if(p.hasThrowable()||!(Reflect.callMethod(p.thisObject,"getMiniView") instanceof View view))return;
                trackCapsule(view);
                view.removeOnAttachStateChangeListener(miniAttachment);view.addOnAttachStateChangeListener(miniAttachment);
                HookConfig c=ShadeHook.snapshot();if(c.enabled&&c.scopedCloud("cloud"))applyCapsuleCorners(view,c.cloudArea,null);
            }
        }));
        // Firmware reapplies drawable bounds while the capsule changes width.
        bind(loader,"capsule-bounds",() -> Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleView",loader,"setCapsuleDrawableWidth",int.class,new HookCallback() {
            @Override protected void afterHookedMethod(Param p) {
                HookConfig c=ShadeHook.snapshot();
                if(!p.hasThrowable()&&c.enabled&&c.scopedCloud("cloud")){
                    View view=(View)p.thisObject;CapsuleState state=capsules.get(view);
                    applyCapsuleCorners(view,c.cloudArea,state==null?null:state.manager);
                }
            }
        }));
        for(String method:new String[]{"onAttachedToWindow","onConfigurationChanged"}) {
            HookCallback callback=new HookCallback() {
                @Override protected void afterHookedMethod(Param p) {
                    if(p.hasThrowable())return;
                    HookConfig c=ShadeHook.snapshot();if(!c.enabled||!c.cloud)return;
                    View view=(View)p.thisObject;
                    if(modern&&shared.containsKey(view))return;
                    Object manager=Reflect.getObjectField(view,managerField);
                    applyCard(view,manager,cardArea(view,c));
                    ShadeHook.observed("cloud-card","corner="+(c.cloudCardArea.cornerEnabled?c.cloudCardArea.corner:"system")+"dp radius="+(c.cloudCardArea.blur?c.cloudCardArea.radius:"system")+" ARGB="+(c.cloudCardArea.tint?Integer.toHexString(c.cloudCardArea.color):"system"));
                }
            };
            bind(loader,"card-"+method,() -> {
                if("onConfigurationChanged".equals(method))Api102Runtime.findAndHookMethod(BASE+"card.ui.view.CardBackgroundView",loader,method,android.content.res.Configuration.class,callback);
                else Api102Runtime.findAndHookMethod(BASE+"card.ui.view.CardBackgroundView",loader,method,callback);
            });
        }
        bind(loader,"card-gradient",() -> Api102Runtime.findAndHookMethod(modern?R8+"cp":BASE+"util.d",loader,"draw",android.graphics.Canvas.class,new HookCallback() {
            @Override protected void beforeHookedMethod(Param p) {
                if(Boolean.TRUE.equals(Reflect.getAdditionalInstanceField(p.thisObject,"thunder.cloud-capsule-decoration")))return;
                HookConfig c=ShadeHook.snapshot();
                java.lang.ref.WeakReference<View> ref=gradients.get(p.thisObject);
                View owner=ref==null?null:ref.get();
                if(modern&&owner==null)return;
                HookConfig.Area area=owner==null?c.cloudCardArea:cardArea(owner,c);
                if(c.enabled&&c.cloud&&area.tint)p.setResult(null);
            }
        }));
        bind(loader,"card-alpha",() -> Api102Runtime.findAndHookMethod(BASE+"card.ui.view.CardBackgroundView",loader,"setBlurRadiusFollowAlpha",float.class,new HookCallback() {
            @Override protected void beforeHookedMethod(Param p) {
                if(modern&&Reflect.getAdditionalInstanceField(p.thisObject,HIDDEN_CARD)!=null){
                    p.setObjectExtra(HIDDEN_CARD,true);p.setResult(null);
                }
            }
            @Override protected void afterHookedMethod(Param p) {
                if(p.getObjectExtra(HIDDEN_CARD)!=null)return;
                HookConfig c=ShadeHook.snapshot();if(p.hasThrowable()||!c.enabled||!c.cloud)return;
                if(!c.cloudCardArea.blur&&!c.cloudLockArea.blur&&!c.cloudNotificationArea().blur)return;
                HookConfig.Area area=cardArea((View)p.thisObject,c);if(!area.blur)return;
                Object manager=Reflect.getObjectField(p.thisObject,managerField);if(manager==null)return;
                float alpha=Math.max(0f,Math.min(1f,((Number)p.args[0]).floatValue()));
                Reflect.callMethod(manager,"setBlurRadius",(int)(area.radius*alpha));
                ShadeHook.resourceHit("cloud-card-blur");
            }
        }));
        if(modern)bind(loader,"card-alpha-deopt",()->Api102Runtime.deoptimizeCallers(
            Reflect.findClass(BASE+"card.ui.view.CardView",loader),"setAlpha","k"));
        for(String type:new String[]{outlineUtil,pressClass})
            bind(loader,"geometry-deopt-"+type,() -> Api102Runtime.deoptimizeCallers(Reflect.findClass(type,loader),type.equals(pressClass)?"b":"c"));
    }
    static View hideCardMaterial(View card,Object owner){
        if(!(Reflect.callMethod(card,"getBgView") instanceof View background))return null;
        Reflect.callMethod(background,"setBlurRadiusFollowAlpha",0f);
        Reflect.setAdditionalInstanceField(background,HIDDEN_CARD,new java.lang.ref.WeakReference<>(owner));
        return background;
    }
    static void restoreCardMaterial(View card,View background,Object owner,boolean expanded){
        if(!(Reflect.getAdditionalInstanceField(background,HIDDEN_CARD) instanceof java.lang.ref.WeakReference<?> ref)||ref.get()!=owner)return;
        Reflect.removeAdditionalInstanceField(background,HIDDEN_CARD);
        if(!background.isAttachedToWindow()||background.getBackground()==null)return;
        try{
            if(expanded){
                if(background.getMeasuredWidth()>0&&background.getMeasuredHeight()>0)Reflect.callMethod(background,"b");
                SharedBackground layers=shared.get(background);
                HookConfig config=ShadeHook.snapshot();
                if(layers!=null&&config.enabled&&config.cloud)
                    applyCardLayers(background,layers.manager.get(),(View)layers.overlay.get(),cardArea(background,config));
            }
        }finally{
            Reflect.callMethod(background,"setBlurRadiusFollowAlpha",card.getAlpha());
            background.invalidateOutline();background.invalidate();
            card.invalidateOutline();card.invalidate();
        }
    }
    private static void applyCardLayers(View view,Object manager,View overlay,HookConfig.Area area){
        applyCard(view,manager,area);
        if(overlay==null)return;
        trackGradients(overlay.getBackground(),view);
        if(area.cornerEnabled)round(overlay.getBackground(),area.corner*view.getResources().getDisplayMetrics().density);
        overlay.invalidate();
    }
    private static Object nativeCorners(Object corners) {
        Object original=Reflect.getAdditionalInstanceField(corners,"thunder.native-corners");
        return original==null?corners:original;
    }
    static boolean inCard(View view) {
        for(int depth=0;view!=null&&depth<32;depth++) {
            if(shared.containsKey(view)||view.getClass().getName().startsWith(BASE+"card.ui.view."))return true;
            Object parent=view.getParent();view=parent instanceof View?(View)parent:null;
        }
        return false;
    }
    private static boolean cardSurface(View view) {
        String name=view.getClass().getName();
        return shared.containsKey(view)||name.startsWith(BASE+"card.")||
            (name.equals("com.oplus.systemui.plugins.shared.template.component.media.view.MediaBackGroundView")&&inCard(view));
    }
    private static void restoreFallbackOutline(View view) {
        NativeOutline saved=fallbackOutlines.remove(view);
        if(saved!=null){view.setOutlineProvider(saved.provider);view.setClipToOutline(saved.clip);view.invalidateOutline();}
    }
    /** Apply the existing native material semantics to the independent cloud shape. */
    static void applyUnifiedMaterial(View view,Object manager,HookConfig.Area area) {
        applyCard(view,manager,area);
    }
    private static void applyCard(View view,Object manager,HookConfig.Area area) {
        trackGradients(view.getBackground(),view);
        boolean nativeBlur=manager!=null && contains(view.getBackground(),
            Reflect.callMethod(manager,"getBackgroundBlurDrawable"));
        if(nativeBlur) {
            applyMaterial(view,manager,area);
            if(area.blur)Reflect.callMethod(manager,"setBlurRadius",area.radius);
        }
        // The translucent gradient shader is an independent dark/color layer.
        // Custom native mixing supplies that color once; hide the extra shader entirely.
        tint(view.getBackground(),area,nativeBlur);
        applyCorners(view,area,!nativeBlur);
    }
    static HookConfig.Area cardArea(View view,HookConfig c) {
        if(c.styleData.containsKey("style_cloud")) {
            String scope=CloudLockHook.scope(view);
            if("cloud_notification".equals(scope))return c.cloudNotificationArea();
            HookConfig.Area selected="cloud_lock".equals(scope)?c.lockCardArea():c.cloudCardArea;
            return CloudLockHook.inNativeCapsule(view)?new HookConfig.Area(selected.blur,selected.radius,selected.tint,selected.color,false,selected.corner):selected;
        }
        HookConfig.Area card=c.cloudCardArea;
        boolean capsule=CloudLockHook.inNativeCapsule(view);
        if(!CloudLockHook.pluginLock(view,c))return capsule?
            new HookConfig.Area(card.blur,card.radius,card.tint,card.color,false,card.corner):card;
        HookConfig.Area lock=c.cloudLockArea;
        ShadeHook.resourceHit("cloud-plugin-lock-material");
        return new HookConfig.Area(lock.blur,lock.radius,lock.tint,lock.color,!capsule&&card.cornerEnabled,card.corner);
    }
    private static void trackGradients(Drawable drawable,View view) {
        if(drawable==null)return;
        if(isGradient(drawable))gradients.put(drawable,new java.lang.ref.WeakReference<>(view));
        else if(drawable instanceof LayerDrawable) {
            LayerDrawable layers=(LayerDrawable)drawable;
            for(int i=0;i<layers.getNumberOfLayers();i++)trackGradients(layers.getDrawable(i),view);
        } else if(drawable instanceof DrawableWrapper)trackGradients(((DrawableWrapper)drawable).getDrawable(),view);
    }
    private static void applyCapsule(View view,CapsuleState state,HookConfig c) {
        if(state.applied==c)return;
        view.setBackground(state.background);
        for(Runnable reset:state.restore)reset.run();
        view.setOutlineProvider(state.outline);view.setClipToOutline(state.clip);
        if(!c.enabled||!c.scopedCloud("cloud")){state.manager=null;state.applied=c;view.invalidate();return;}
        HookConfig.Area area=c.cloudArea;
        if(area.blur) {
            state.manager=Reflect.newInstance(Reflect.findClass("com.oplus.view.ViewRootManager",view.getClass().getClassLoader()),view);
            applyMaterial(view,state.manager,area,true);
            Reflect.callMethod(state.manager,"setBlurRadius",area.radius);
            Object drawable=Reflect.callMethod(state.manager,"getBackgroundBlurDrawable");
            if(!(drawable instanceof Drawable))throw new IllegalStateException("Native capsule blur drawable unavailable");
            view.setBackground((Drawable)drawable);
            ShadeHook.resourceHit("cloud-capsule-blur");
        } else {state.manager=null;tint(view.getBackground(),area,false);}
        applyCapsuleCorners(view,area,state.manager);
        state.applied=c;view.invalidate();view.invalidateOutline();
    }
    private static void applyCapsuleCorners(View view,HookConfig.Area area,Object manager) {
        float radius=CloudSurfacePolicy.radius(view.getWidth(),view.getHeight(),Math.min(view.getWidth(),view.getHeight())/2f,
            area.cornerEnabled,area.corner,view.getResources().getDisplayMetrics().density);
        round(view.getBackground(),radius,false);round(view.getForeground(),radius,false);
        if(manager!=null)Reflect.callMethod(manager,"setCornerRadius",radius);
        // Capsule ends are semicircles. G2's card smoothing remains visibly square
        // at the half-height limit, regardless of how far the slider is increased.
        Object corners=Reflect.newInstance(Reflect.findClass("kotlin.Triple",view.getContext().getClassLoader()),0,radius,0f);
        ViewOutlineProvider outline=view.getOutlineProvider();
        if(outline!=null&&Boolean.TRUE.equals(Reflect.getAdditionalInstanceField(outline,"thunder.cloud-capsule-outline")))
            Reflect.setObjectField(outline,"b",corners);
        else {
            outline=createOutline(view,view.getContext().getClassLoader(),null,corners);
            Reflect.setAdditionalInstanceField(outline,"thunder.cloud-capsule-outline",true);view.setOutlineProvider(outline);
        }
        view.setClipToOutline(true);view.invalidateOutline();
    }
    static ViewOutlineProvider createOutline(View view,ClassLoader loader,Object rect,Object corners) {
        if(!modernPlugin(loader))
            return (ViewOutlineProvider)Reflect.newInstance(Reflect.findClass(LEGACY_OUTLINE,loader),rect,corners);
        try {
            Reflect.findClass(R8+"cg1",loader).getDeclaredMethod("c",View.class,android.graphics.Rect.class,
                float.class,corners.getClass(),int.class).invoke(null,view,rect,1f,corners,0);
            return view.getOutlineProvider();
        }catch(ReflectiveOperationException error){throw new IllegalStateException("Cloud outline installer",error);}
    }
    static boolean modernPlugin(ClassLoader loader) {
        Boolean modern=installed.get(loader);
        return modern!=null?modern:Reflect.hasClass(OVERLAY,loader);
    }
    private static boolean isGradient(Drawable drawable) {
        String name=drawable.getClass().getName();return name.equals(BASE+"util.d")||name.equals(R8+"cp");
    }
    private static String gradientCorners(Drawable drawable){return drawable.getClass().getName().equals(R8+"cp")?"e":"d";}
    private static boolean contains(Drawable drawable,Object target) {
        if(drawable==null||target==null)return false;
        if(drawable==target)return true;
        if(drawable instanceof LayerDrawable) {
            LayerDrawable layers=(LayerDrawable)drawable;
            for(int i=0;i<layers.getNumberOfLayers();i++)if(contains(layers.getDrawable(i),target))return true;
        } else if(drawable instanceof DrawableWrapper)return contains(((DrawableWrapper)drawable).getDrawable(),target);
        return false;
    }
    private static void tint(Drawable drawable,HookConfig.Area area,boolean nativeBlur) {
        if(drawable==null||!area.tint)return;
        java.util.ArrayList<Drawable> fills=new java.util.ArrayList<>();
        collectFills(drawable,fills);
        // LayerDrawable draws in index order. Tint only its last fill; clear every
        // other fill so nested backgrounds cannot multiply the chosen opacity.
        for(int i=0;i<fills.size();i++) {
            Drawable fill=fills.get(i).mutate();
            int color=!nativeBlur&&i==fills.size()-1?area.color:0;
            fill.clearColorFilter();
            if(fill instanceof GradientDrawable)((GradientDrawable)fill).setColor(color);
            else ((ColorDrawable)fill).setColor(color);
        }
    }
    private static void collectFills(Drawable drawable,java.util.ArrayList<Drawable> fills) {
        if(drawable==null)return;
        if(drawable.getClass().getName().equals(BASE+"util.d")) {
            // setAlpha alone leaves the native cached LinearGradient in place.
            Reflect.setObjectField(drawable,"g",null);drawable.invalidateSelf();
        } else if(drawable instanceof LayerDrawable) {
            LayerDrawable layers=(LayerDrawable)drawable;
            for(int i=0;i<layers.getNumberOfLayers();i++)collectFills(layers.getDrawable(i),fills);
        } else if(drawable instanceof DrawableWrapper)collectFills(((DrawableWrapper)drawable).getDrawable(),fills);
        else if(drawable instanceof ColorDrawable)fills.add(drawable);
        else if(drawable instanceof GradientDrawable) {
            GradientDrawable gradient=(GradientDrawable)drawable;
            // Stroke-only drawables must not acquire a solid rectangular fill.
            if(gradient.getColor()!=null||gradient.getColors()!=null)fills.add(drawable);
        }
    }
    static void remember(Drawable drawable,java.util.ArrayList<Runnable> restore) {
        if(drawable!=null) {
            android.graphics.ColorFilter filter=drawable.getColorFilter();
            restore.add(() -> drawable.setColorFilter(filter));
        }
        if(drawable instanceof ColorDrawable) {
            int color=((ColorDrawable)drawable).getColor();
            restore.add(() -> ((ColorDrawable)drawable).setColor(color));
        } else if(drawable instanceof GradientDrawable) {
            GradientDrawable gradient=(GradientDrawable)drawable;
            CloudCornerGeometry.Gradient nativeSmooth=new CloudCornerGeometry.Gradient(gradient);
            restore.add(nativeSmooth::restore);
            float radius=gradient.getCornerRadius();float[] radii=gradient.getCornerRadii();
            if(radii!=null)radii=radii.clone();final float[] corners=radii;
            android.content.res.ColorStateList color=gradient.getColor();int[] colors=gradient.getColors();
            restore.add(() -> {if(corners==null)gradient.setCornerRadius(radius);else gradient.setCornerRadii(corners);
                if(colors!=null)gradient.setColors(colors);else if(color!=null)gradient.setColor(color);});
        } else if(drawable instanceof LayerDrawable) {
            LayerDrawable layers=(LayerDrawable)drawable;
            for(int i=0;i<layers.getNumberOfLayers();i++)remember(layers.getDrawable(i),restore);
        } else if(drawable instanceof DrawableWrapper)remember(((DrawableWrapper)drawable).getDrawable(),restore);
        else if(drawable!=null&&isGradient(drawable)) {
            String field=gradientCorners(drawable);
            Object corners=Reflect.getObjectField(drawable,field);
            restore.add(() -> Reflect.setObjectField(drawable,field,corners));
        }
    }
    static void refresh() {
        java.util.ArrayList<View> parents;
        synchronized(outlines){parents=new java.util.ArrayList<>(outlines.keySet());}
        for(View view:parents){view.invalidateOutline();view.invalidate();}
        java.util.ArrayList<Map.Entry<View,SharedBackground>> backgrounds;
        synchronized(shared){backgrounds=new java.util.ArrayList<>(shared.entrySet());}
        for(Map.Entry<View,SharedBackground> entry:backgrounds)try {
            restoreFallbackOutline(entry.getKey());
            Object factory=entry.getValue().factory;
            if(factory!=null&&factory.getClass().getName().equals(R8+"t41")){
                if(entry.getKey().isAttachedToWindow())Reflect.callMethod(factory,"l",entry.getKey(),entry.getValue().manager.get(),entry.getValue().overlay.get());
            }else if(factory!=null)Reflect.callMethod(factory,"b",entry.getKey(),entry.getValue().manager.get());
        } catch(Throwable error){ShadeHook.frameworkFailure("cloud-refresh-background",error);}
        java.util.ArrayList<Map.Entry<View,CapsuleState>> current;
        synchronized(capsules){current=new java.util.ArrayList<>(capsules.entrySet());}
        for(Map.Entry<View,CapsuleState> entry:current)try {applyCapsule(entry.getKey(),entry.getValue(),ShadeHook.snapshot());}
        catch(Throwable error){ShadeHook.frameworkFailure("cloud-refresh-capsule",error);}
        CloudMorphHook.refresh();
    }
    private static void applyMaterial(View view,Object manager,HookConfig.Area area) {
        applyMaterial(view,manager,area,false);
    }
    private static void applyMaterial(View view,Object manager,HookConfig.Area area,boolean capsule) {
        // Mini is a framework FrameLayout; its class loader cannot see plugin
        // util.c, while its inflation Context retains the plugin loader.
        ClassLoader loader=view.getContext().getClassLoader();
        if(capsule) {
            float radius=CloudSurfacePolicy.radius(view.getWidth(),view.getHeight(),Math.min(view.getWidth(),view.getHeight())/2f,
                area.cornerEnabled,area.corner,view.getResources().getDisplayMetrics().density);
            Reflect.callMethod(manager,"setCornerRadius",radius);
        } else if(area.cornerEnabled) {
            Reflect.callMethod(manager,"setCornerRadius",area.corner*view.getResources().getDisplayMetrics().density);
        }
        if(area.tint) {
            int color=area.color;
            Object param=Reflect.newInstance(Reflect.findClass("com.oplus.graphics.OplusBlurParam",loader));
            Reflect.callMethod(param,"setBlurType",2);
            try {
                Object geometry=cornerDefaults(loader);
                int type=((Number)Reflect.callMethod(geometry,"d")).intValue();
                boolean circularCapsule=capsule;
                Reflect.callMethod(param,"setSmoothCornerType",circularCapsule?0:type==2?1:0);
                Reflect.callMethod(param,"setSmoothCornerWeight",circularCapsule
                    ?CloudCornerGeometry.nonSmoothWeight(loader)
                    :((Number)Reflect.callMethod(geometry,"f")).floatValue());
            } catch(ReflectiveOperationException error){throw new IllegalStateException("Cloud smooth corners unavailable",error);}
            float[] top={(color>>16&255)/255f,(color>>8&255)/255f,(color&255)/255f,(color>>>24)/255f};
            Reflect.callMethod(param,"setMaterialParams",color>>>24==0?0:1,new float[4],top);
            Reflect.callMethod(manager,"setBlurParams",param);
            ShadeHook.resourceHit("cloud-native-tint");
        }
    }
    private static void applyCorners(View view,HookConfig.Area area,boolean fallbackOutline) {
        if(!area.cornerEnabled)return;
        float radius=area.corner*view.getResources().getDisplayMetrics().density;
        round(view.getBackground(),radius);round(view.getForeground(),radius);
        if(fallbackOutline) {
            fallbackOutlines.putIfAbsent(view,new NativeOutline(view.getOutlineProvider(),view.getClipToOutline()));
            // Use the plugin's own smooth outline. A plain setRoundRect clips a
            // different curve from its G2 gradient, template and press layers.
            ViewOutlineProvider original=view.getOutlineProvider();
            boolean nativeProvider=original!=null&&(original.getClass().getName().equals(LEGACY_OUTLINE)||original.getClass().getName().equals(R8+"bg1"));
            ClassLoader loader=nativeProvider?original.getClass().getClassLoader():view.getContext().getClassLoader();
            Object corners;
            Object rect=null;float scale=1f;
            if(nativeProvider) {
                rect=Reflect.getObjectField(original,"a");
                corners=nativeCorners(Reflect.getObjectField(original,"b"));
                Object savedScale=Reflect.getAdditionalInstanceField(original,"thunder.cloud-corner-scale");
                if(savedScale instanceof Number)scale=((Number)savedScale).floatValue();
            } else try {
                corners=nativeCorners(cornerDefaults(loader));
            } catch(ReflectiveOperationException error){throw new IllegalStateException("Cloud outline geometry unavailable",error);}
            ViewOutlineProvider outline=createOutline(view,loader,rect,cornerConfig(corners,radius*scale));
            Reflect.setAdditionalInstanceField(outline,"thunder.cloud-corner-scale",scale);
            view.setOutlineProvider(outline);
            view.setClipToOutline(true);
            view.invalidateOutline();
        }
        view.invalidate();
    }
    static Object cornerDefaults(ClassLoader loader)throws ReflectiveOperationException {
        return Reflect.findClass(modernPlugin(loader)?R8+"tj":BASE+"util.c",loader).getDeclaredMethod("f").invoke(null);
    }
    static void round(Drawable drawable,float radius) {
        round(drawable,radius,true);
    }
    static void round(Drawable drawable,float radius,boolean smooth) {
        roundContinuous(drawable,radius,smooth?CloudCornerGeometry.WEIGHT:-1f);
    }
    /** A zero weight is a circular endpoint in the same native G2 path family. */
    static void roundContinuous(Drawable drawable,float radius,float weight) {
        if(drawable==null)return;
        drawable=drawable.mutate();
        boolean smooth=weight>=0;
        if(drawable instanceof GradientDrawable gradient) {
            Object extension=Reflect.getObjectField(drawable,"mGradientDrawableExt");
            Reflect.callMethod(extension,"setSmoothRoundStyle",smooth,Math.max(0,weight),smooth?1:0);
            gradient.setCornerRadius(radius);
        }else if(drawable instanceof LayerDrawable layers) {
            for(int i=0;i<layers.getNumberOfLayers();i++)roundContinuous(layers.getDrawable(i),radius,weight);
        }else if(drawable instanceof DrawableWrapper wrapper)roundContinuous(wrapper.getDrawable(),radius,weight);
        else if(isGradient(drawable)) {
            String field=gradientCorners(drawable);
            Object corners=Reflect.getObjectField(drawable,field);
            if(corners==null)return;
            Reflect.setObjectField(drawable,field,Reflect.newInstance(corners.getClass(),smooth?2:0,radius,Math.max(0,weight)));
            if(field.equals("e"))((android.graphics.Path)Reflect.getObjectField(drawable,"g")).rewind();
            drawable.invalidateSelf();
        }
    }
    private static Object cornerConfig(Object corners,float radius) {
        Object replacement=Reflect.newInstance(corners.getClass(),2,radius,CloudCornerGeometry.WEIGHT);
        Object nativeCorners=Reflect.getAdditionalInstanceField(corners,"thunder.native-corners");
        Reflect.setAdditionalInstanceField(replacement,"thunder.native-corners",nativeCorners==null?corners:nativeCorners);
        return replacement;
    }
    private static void bind(ClassLoader loader,String key,Runnable action) {
        try {action.run();ShadeHook.hookRegistered("cloud-"+key);}catch(Throwable error){ShadeHook.frameworkFailure("cloud-"+key,error);}
    }
}
