package io.github.baishangui.thunder;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/** Native scenes supply business lifecycle; one independent persistent body owns the visual form. */
final class CloudMorphHook {
    private static final String BASE="com.oplus.systemui.plugins.seedling.";
    private static final String MORPH="thunder.cloud-morph";
    private static final Map<View,Motion> active=new IdentityHashMap<>();
    private static final Map<View,CloudMorphSurface> sessions=new IdentityHashMap<>();
    // w belongs to the persistent outer host window, including periods without a Body.
    private static final Map<View,Boolean> hostVisibility=new WeakHashMap<>();
    private static boolean shadeExpanded;
    static void shadeExpanded(boolean expanded) {
        if(shadeExpanded==expanded)return;
        shadeExpanded=expanded;
        // Native card->capsule completion can emit a late w(true). The shade
        // owns a separate gate, so that completion cannot reopen above it.
        for(var entry:new ArrayList<>(sessions.entrySet())) {
            CloudMorphSurface surface=entry.getValue();
            if(!surface.disposed())surface.hostVisibility(!expanded&&hostVisibility.getOrDefault(entry.getKey(),true));
        }
        ShadeHook.observed("cloud-shade-gate",expanded?"blocked":"released");
    }
    private static final Map<View,ValueAnimator> capsuleClocks=new IdentityHashMap<>();
    private static final Map<View,Frame> capsuleGoals=new WeakHashMap<>();
    private static final Map<View,Motion> containerMotions=new IdentityHashMap<>();
    private static final Map<View,Motion> awaitingMotions=new IdentityHashMap<>();
    private static final Map<View,Request> pendingEntries=new IdentityHashMap<>();
    private static final Map<View,CapsuleEndpoint> capsuleEndpoints=new WeakHashMap<>();
    private static final Map<View,Frame> velocities=new WeakHashMap<>();
    private static final Map<View,Frame> capsuleAnchors=new WeakHashMap<>();
    private static final Map<View,java.lang.ref.WeakReference<View>> lastCapsules=new WeakHashMap<>();
    private static final Map<View,Frame> cameraAnchors=new WeakHashMap<>();
    private static final Map<View,Object> nativeContentRevisions=new WeakHashMap<>();
    private static final Map<View,Object> pendingContentRevisions=new IdentityHashMap<>();
    private static final Map<Motion,Boolean> running=new IdentityHashMap<>();
    private static final Map<Object,java.util.Set<Motion>> supersededCloses=new IdentityHashMap<>();
    private static final Map<Object,View> windowOwners=new IdentityHashMap<>();
    private static final Map<Object,Motion> windows=new IdentityHashMap<>();
    private static final Handler layoutHandler=new Handler(Looper.getMainLooper());
    private static final PathInterpolator LINEAR=new PathInterpolator(0f,0f,1f,1f);
    static record Frame(float x,float y,float width,float height,float radius,float progress) { }
    private enum Mode { NORMAL_OPEN,NORMAL_CLOSE,INSTANT_OPEN,BLANK_OPEN,INSTANT_CLOSE,CAPSULE_ENTER,CAPSULE_UPDATE,CAPSULE_HIDE,CARD_HIDE }
    private record CapsuleGoal(String key,int width,Boolean mini) {
        CapsuleGoal(String key,int width){this(key,width,null);}
    }
    private record CapsuleEndpoint(View capsule,String key,String previousKey,int width,int measuredWidth) { }
    private record NativeTargets(View container,Object window) { }
    private record Request(Object builder,Mode mode,ClassLoader loader,CapsuleGoal goal,NativeTargets nativeTargets) {
        Object window() {
            if(nativeTargets!=null)return nativeTargets.window;
            if(mode==Mode.CARD_HIDE)return dismissalWindow(this);
            if(capsuleOnly(mode))return builder;
            return Reflect.getObjectField(builder,mode==Mode.NORMAL_OPEN||mode==Mode.NORMAL_CLOSE?"j":"k");
        }
    }
    private record Target(View view,View owner,boolean instant) { }
    private record ContentSnapshot(Object revision) { }
    private record EngineRevision(Object model,int fingerprint) { }
    private record Spec(View capsule,View container,List<Target> cards,boolean opening,ClassLoader loader) { }

    private static Mode mode(Object builder) {
        Object type=Reflect.callMethod(builder,"f");
        if(!(type instanceof Enum<?> scene))return null;
        return switch(scene.name()) {
            case "CAPSULE_TO_CARD" -> Mode.NORMAL_OPEN;
            case "CARD_TO_CAPSULE","CARD_TO_CAPSULE_BY_INTERRUPT" -> Mode.NORMAL_CLOSE;
            case "CAPSULE_TO_LARGE_INSTANT_CARD","CAPSULE_TO_SMALL_INSTANT_CARD" -> Mode.INSTANT_OPEN;
            case "CAPSULE_TO_SMALL_INSTANT_CARD_WITH_BLANK" -> Mode.BLANK_OPEN;
            case "LARGE_INSTANT_CARD_TO_CAPSULE","SMALL_INSTANT_CARD_TO_CAPSULE","SMALL_INSTANT_CARD_TO_CAPSULE_WITH_BLANK" -> Mode.INSTANT_CLOSE;
            case "APP_TO_CAPSULE","APP_TO_CAPSULE_WITH_NONE","CAPSULE_APPEAR" -> Mode.CAPSULE_ENTER;
            case "CAPSULE_WIDTH_CHANGE","CAPSULE_SEIZE","CAPSULE_BUBBLE_SWITCH","CAPSULE_UPDATE_DATA_WITHOUT_ANIM" -> Mode.CAPSULE_UPDATE;
            case "CAPSULE_DISAPPEAR" -> Mode.CAPSULE_HIDE;
            case "CARD_DISAPPEAR","CARD_DISAPPEAR_WITHOUT_ANIM","CARD_DISAPPEAR_DOO_ANIM",
                "LARGE_INSTANT_CARD_DISAPPEAR","SMALL_INSTANT_CARD_DISAPPEAR",
                "CARD_CAPSULE_DISAPPEAR_BY_INTERRUPT","LARGE_INSTANT_CARD_CAPSULE_DISAPPEAR_BY_INTERRUPT",
                "SMALL_INSTANT_CARD_CAPSULE_DISAPPEAR_BY_INTERRUPT" -> Mode.CARD_HIDE;
            default -> null;
        };
    }

    private static Request request(Object builder,Mode mode,ClassLoader loader,Object state) {
        CapsuleGoal goal=null;
        if(state!=null&&capsuleOnly(mode)&&mode!=Mode.CAPSULE_HIDE){
            String type=state.getClass().getName();
            boolean bubble=mode==Mode.CAPSULE_UPDATE&&builder.getClass().getName().equals(BASE+"animatorscenes.j");
            if(bubble&&type.equals(BASE+"statemachine.fluid.b")) {
                Object data=Reflect.getObjectField(state,"e");
                goal=bubbleGoal(Reflect.getObjectField(Reflect.getObjectField(data,"b"),"g"));
            }else if(type.equals(BASE+"statemachine.fluid.d")||type.equals(BASE+"statemachine.fluid.g")){
                Object model=Reflect.getObjectField(state,"e");
                if(model!=null&&model.getClass().getName().equals(BASE+"capsule.ui.viewmodel.o")){
                    Object ui=Reflect.callMethod(model,"z");
                    if(bubble)goal=bubbleGoal(ui);
                    if(goal==null&&ui!=null&&Reflect.getObjectField(ui,"b") instanceof String key)goal=new CapsuleGoal(key,0);
                }
            }else if(type.equals(BASE+"statemachine.fluid.i")){
                Object update=Reflect.getObjectField(state,"e");
                Object data=Reflect.getObjectField(update,"c");
                Object values=Reflect.getObjectField(data,"d");
                // A/P animate Drawable bounds while the laid-out wrapper can keep
                // its old width. Only the final segment is an endpoint; a live
                // getCapsuleDrawableWidth() is an intermediate presentation.
                if(values instanceof List<?> segments&&!segments.isEmpty()){
                    Object width=Reflect.callMethod(segments.get(segments.size()-1),"c");
                    if(width instanceof Number value&&value.intValue()>0)goal=new CapsuleGoal(null,value.intValue());
                }
            }
        }
        return new Request(builder,mode,loader,goal,null);
    }
    private static CapsuleGoal bubbleGoal(Object ui) {
        if(ui==null||!(Reflect.getObjectField(ui,"c") instanceof Enum<?> state))return null;
        if(state.name().equals("MIN"))return new CapsuleGoal(null,0,true);
        return state.name().equals("NORMAL")&&Reflect.getObjectField(ui,"b") instanceof String key?new CapsuleGoal(key,0,false):null;
    }

    private static void installNativeScenes(ClassLoader loader) {
        String prefix=CloudHook.R8;
        bind("native-builder",()->Api102Runtime.findAndHookMethod(prefix+"af1",loader,"invoke",new HookCallback(){
            @Override protected void beforeHookedMethod(Param param)throws Throwable {
                if(!enabled())return;
                Object builder=Reflect.getObjectField(param.thisObject,"c");
                Mode mode=mode(builder);
                if(mode==Mode.CAPSULE_ENTER||mode==Mode.CAPSULE_UPDATE)return;
                Object plugin=Reflect.findClass(prefix+"xk",loader).getDeclaredField("f").get(null);
                Object host=plugin==null?null:Reflect.getObjectField(plugin,"c");
                if(host==null||!(Reflect.callMethod(host,"l") instanceof View container))return;
                if(mode==null||cardless(mode)){
                    Motion waiting=awaitingMotions.get(container);
                    if(waiting!=null&&waiting.request.nativeTargets!=null)waiting.finish(true);
                    Motion motion=containerMotions.get(container);
                    if(motion!=null&&motion.request.nativeTargets!=null)motion.finish(true);
                    return;
                }
                Object window=Reflect.findClass(prefix+"ia1",loader).getDeclaredField("p").get(null);
                if(window==null)return;
                param.setObjectExtra(MORPH,new Request(builder,mode,loader,null,new NativeTargets(container,window)));
            }
            @Override protected void afterHookedMethod(Param param){
                if(!param.hasThrowable()&&param.getResult()!=null&&param.getObjectExtra(MORPH) instanceof Request request)
                    Reflect.setAdditionalInstanceField(param.getResult(),MORPH,request);
            }
        }));
        bind("native-clock",()->Api102Runtime.findAndHookMethod(prefix+"z4",loader,"r",prefix+"t11",sceneClock()));
        bind("native-position",()->Api102Runtime.findAndHookMethod(prefix+"co",loader,"e",new HookCallback(){
            @Override protected void beforeHookedMethod(Param param){
                if(Reflect.callMethod(param.thisObject,"getCardContainer") instanceof View card)positionNativeCard(card);
            }
        }));
        bind("native-deopt",()->Api102Runtime.deoptimizeCallers(Reflect.findClass(prefix+"z4",loader),"e","g"));
        bind("native-builder-deopt",()->Api102Runtime.deoptimizeCallers(Reflect.findClass(prefix+"af1",loader),"invoke"));
    }
    private record NativeOffset(float baseX,float baseY,float appliedX,float appliedY) { }
    private static void positionNativeCard(View card){
        String key="thunder.native-card-offset";
        NativeOffset previous=(NativeOffset)Reflect.getAdditionalInstanceField(card,key);
        HookConfig config=ShadeHook.snapshot();
        boolean active=config.enabled&&config.scopedCloud("cloud")&&config.cloudCardPositionEnabled;
        if(!active&&previous==null)return;
        float baseX=card.getTranslationX(),baseY=card.getTranslationY();
        if(previous!=null){
            if(baseX==previous.appliedX)baseX=previous.baseX;
            if(baseY==previous.appliedY)baseY=previous.baseY;
        }
        float targetX=baseX,targetY=baseY;
        if(active&&card.getWidth()>0&&card.getHeight()>0){
            var display=card.getResources().getDisplayMetrics();
            float[] origin=location(card);
            float left=origin[0]+baseX,top=origin[1]+baseY;
            if(card.getWidth()<display.widthPixels)targetX+=Math.max(-left,Math.min(display.widthPixels-left-card.getWidth(),config.cloudCardOffsetX*display.density));
            if(card.getHeight()<display.heightPixels)targetY+=Math.max(-top,Math.min(display.heightPixels-top-card.getHeight(),config.cloudCardOffsetY*display.density));
        }
        if(active)Reflect.setAdditionalInstanceField(card,key,new NativeOffset(baseX,baseY,targetX,targetY));
        else Reflect.removeAdditionalInstanceField(card,key);
        card.setTranslationX(targetX);card.setTranslationY(targetY);
    }

    static void install(ClassLoader loader,boolean modern) {
        String controller=modern?CloudHook.R8+"kk":BASE+"capsule.h";
        String windowClass=modern?CloudHook.R8+"ia1":BASE+"card.window.i";
        bind("shade-visibility",()->Api102Runtime.findAndHookMethod(
            "com.android.systemui.shade.NotificationShadeWindowControllerImpl",loader,"onShadeOrQsExpanded",Boolean.class,
            new HookCallback(){@Override protected void afterHookedMethod(Param p){
                if(!p.hasThrowable())shadeExpanded(Boolean.TRUE.equals(p.args[0]));
            }}));
        for(String method:new String[]{"j","e"})bind("window-"+method,() -> {
            HookCallback callback=new HookCallback() {
                @Override protected void beforeHookedMethod(Param p) {
                    if(method.equals("j")&&Boolean.TRUE.equals(p.args[0]))return;
                    if(modern)return;
                    if(supersededCloses.containsKey(p.thisObject)){p.setObjectExtra(MORPH,true);p.setResult(null);ShadeHook.resourceHit("cloud-morph-stale-hide-dropped");return;}
                    Motion motion=windows.get(p.thisObject);
                    if(motion==null||motion.closed||!motion.started||motion.visualEnded||motion.spec.opening)return;
                    motion.deferred.put(method,p.args.clone());p.setObjectExtra(MORPH,true);p.setResult(null);
                    ShadeHook.resourceHit("cloud-morph-window-handoff");
                }
                @Override protected void afterHookedMethod(Param p) {
                    if(p.hasThrowable()||p.getObjectExtra(MORPH)!=null||method.equals("j")&&Boolean.TRUE.equals(p.args[0]))return;
                    View container=windowOwners.get(p.thisObject);
                    if(container==null||!(Reflect.getObjectField(p.thisObject,"g") instanceof View root)||
                        root.getVisibility()==View.VISIBLE&&root.isAttachedToWindow())return;
                    windowOwners.remove(p.thisObject);
                    Motion motion=containerMotions.get(container);
                    if(motion!=null&&!motion.spec.opening){
                        if(modern&&motion.visualEnded)motion.finish(false);
                        return;
                    }
                    if(modern&&motion!=null){motion.finish(true);return;}
                    CloudMorphSurface shared=sessions.get(container);
                    if(shared!=null&&shared.hasCardInput())shared.dispose();
                }
            };
            if(method.equals("j"))Api102Runtime.findAndHookMethod(windowClass,loader,method,boolean.class,callback);
            else Api102Runtime.findAndHookMethod(windowClass,loader,method,callback);
        });
        bind("capsule-layout",() -> Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleContainer",loader,"onLayout",
            boolean.class,int.class,int.class,int.class,int.class,new HookCallback(){
                @Override protected void afterHookedMethod(Param p){
                    if(p.hasThrowable()||!enabled())return;
                    try{
                        View container=(View)p.thisObject;
                        if(modern){
                            if(!containerMotions.containsKey(container)&&container.getVisibility()==View.VISIBLE)
                                rememberAnchor(container,true);
                        }else syncCapsule(container,loader);
                    }
                    catch(Throwable error){ShadeHook.frameworkFailure("cloud-capsule-sync",error);}
                }
            }));
        if(!modern)bind("camera-position",()->Api102Runtime.findAndHookMethod(controller,loader,"f",int.class,Rect.class,Rect.class,new HookCallback(){
            @Override protected void afterHookedMethod(Param p){
                if(p.hasThrowable()||!(Reflect.callMethod(p.thisObject,"l") instanceof View container))return;
                Rect hole=(Rect)p.args[1];
                int diameter=Math.min(hole.width(),hole.height());
                if(diameter<=0||Math.max(hole.width(),hole.height())>diameter*1.2f)cameraAnchors.remove(container);
                else cameraAnchors.put(container,new Frame((hole.left+hole.right-diameter)/2f,(hole.top+hole.bottom-diameter)/2f,
                    diameter,diameter,diameter/2f,0));
            }
        }));
        if(!modern)bind("capsule-input",() -> Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleContainerRoot",loader,"dispatchTouchEvent",
            android.view.MotionEvent.class,new HookCallback(){
                @Override protected void beforeHookedMethod(Param p){
                    if(!CloudMorphSurface.forwardingTouch()&&CloudMorphSurface.sourceRootOwnsInput((View)p.thisObject))p.setResult(false);
                }
            }));
        // Native press feedback is intentionally preserved. Morph starts after release.
        bind("capsule-anchor",() -> Api102Runtime.findAndHookMethod(BASE+"capsule.ui.view.CapsuleContainerRoot",loader,"onTouchEvent",
            android.view.MotionEvent.class,new HookCallback() {
                @Override protected void beforeHookedMethod(Param p) {
                    if(!enabled()){refresh();return;}
                    Object handler=Reflect.getObjectField(p.thisObject,modern?"c":"b");
                    if(handler==null)return;
                    Object container=Reflect.getObjectField(handler,"b");
                    if(container==null)return;
                    if(container instanceof View parent)rememberAnchor(parent,modern);
                }
            }));
        bind("host-visibility",()->Api102Runtime.findAndHookMethod(controller,loader,"w",boolean.class,new HookCallback(){
            @Override protected void afterHookedMethod(Param p){
                if(p.hasThrowable())return;
                Object view=Reflect.callMethod(p.thisObject,"l");
                if(view instanceof View container){
                    boolean shown=(Boolean)p.args[0];hostVisibility.put(container,shown);
                    CloudMorphSurface shared=sessions.get(container);if(shared!=null)shared.hostVisibility(shown&&!shadeExpanded);
                }
            }
        }));
        if(modern){installNativeScenes(loader);return;}
        CloudTextHook.install(loader);
        bind("text-renderer",CloudTextRenderer::install);
        installContentRevisions(loader);
        // Card scenes, including the blank variants y / J0, pass through B0.
        // Keep its outer fraction-condition fragment: it advances the host's event state.
        bind("builder",() -> Api102Runtime.findAndHookMethod(BASE+"animatorscenes.B0",loader,"invoke",new HookCallback() {
            @Override protected void beforeHookedMethod(Param p) {
                if(!enabled()){refresh();return;}
                Object builder=Reflect.getObjectField(p.thisObject,"b");Mode mode=mode(builder);
                Object kind=Reflect.callMethod(builder,"f");
                if(kind instanceof Enum<?> scene&&(scene.name().contains("_TO_APP")||scene.name().equals("LOCKSCREEN_TO_CARD")||scene.name().equals("CARD_TO_CAPSULE_WITHOUT_ANIM"))) {
                    supersededCloses.clear();windowOwners.clear();pendingEntries.clear();capsuleEndpoints.clear();
                    for(Motion motion:new ArrayList<>(running.keySet()))motion.finish(true,true);
                    for(CloudMorphSurface shared:new ArrayList<>(sessions.values()))shared.dispose();
                }
                if(mode!=null){p.setObjectExtra(MORPH,request(builder,mode,loader,Reflect.getObjectField(p.thisObject,"d")));ShadeHook.resourceHit("cloud-morph-build");}
            }
            @Override protected void afterHookedMethod(Param p) {
                if(p.hasThrowable()||p.getResult()==null||!(p.getObjectExtra(MORPH) instanceof Request request))return;
                List<?> fragments=(List<?>)Reflect.getObjectField(p.getResult(),"o");
                if(fragments.isEmpty()&&request.mode!=Mode.CARD_HIDE){releaseEntry(request.builder,true);return;}
                Object scene=fragments.isEmpty()?null:fragments.get(0);
                if(scene!=null&&!Reflect.findClass(BASE+"engine.animatorengine.h",loader).isInstance(scene))return;
                // c() also tags capsule graphs which are returned directly.
                // B0 promotes that graph into this outer lifecycle; retaining
                // both tags attaches two Motion owners during recursive g().
                if(scene!=null)Reflect.removeAdditionalInstanceField(scene,MORPH);
                // Observe the outer lifecycle; never replace or pause the host's animator.
                Reflect.setAdditionalInstanceField(p.getResult(),MORPH,request);
                ShadeHook.observed("cloud-morph-entry",((Enum<?>)Reflect.callMethod(request.builder,"f")).name());
            }
        }));
        bind("clock",() -> Api102Runtime.findAndHookMethod(BASE+"engine.animatorengine.h",loader,"g",
            BASE+"engine.animatorengine.o",sceneClock()));
        // Reserve entry before native binding/layout. Otherwise onLayout can finish
        // its own appearance before the real app-arrival graph is even started.
        for(String scene:new String[]{"e","f","h","j"})bind("prepare-entry-"+scene,()->
            Api102Runtime.findAndHookMethod(BASE+"animatorscenes."+scene,loader,"p",BASE+"statemachine.event.b",BASE+"statemachine.fluid.Q","kotlin.jvm.functions.Function0",new HookCallback(){
                @Override protected void beforeHookedMethod(Param p){
                    if(!enabled())return;
                    Mode entry=mode(p.thisObject);
                    if(entry==null)return;
                    Request request=request(p.thisObject,entry,loader,p.args[1]);
                    if(entry!=Mode.CAPSULE_ENTER&&(request.goal==null||request.goal.mini==null))return;
                    // p() binds the CapsuleView itself; reserve the persistent container
                    // even when its incoming content has not been created yet.
                    View container=resolveContainer(request);
                    if(container!=null){pendingEntries.put(container,request);stopCapsuleClock(container);}
                }
                @Override protected void afterHookedMethod(Param p){if(p.hasThrowable())releaseEntry(p.thisObject,true);}
            }));
        // Capsule scenes can return their graph directly and never execute B0.
        // In particular m handles service slides and A owns Drawable-only widths.
        for(String scene:new String[]{"e","f","h","m","A","j"})bind("direct-entry-"+scene,()->
            Api102Runtime.findAndHookMethod(BASE+"animatorscenes."+scene,loader,"c",BASE+"statemachine.event.b",BASE+"statemachine.fluid.Q",new HookCallback(){
                @Override protected void afterHookedMethod(Param p){
                    if(p.hasThrowable()||p.getResult()==null||!enabled()){releaseEntry(p.thisObject,true);return;}
                    Mode entry=mode(p.thisObject);
                    if(entry!=null){Reflect.setAdditionalInstanceField(p.getResult(),MORPH,request(p.thisObject,entry,loader,p.args.length>1?p.args[1]:null));ShadeHook.observed("cloud-morph-direct-entry",entry.name());}
                }
            }));
        bind("capsule-visibility",()->Api102Runtime.findAndHookMethod(BASE+"capsule.h",loader,"y",boolean.class,boolean.class,new HookCallback(){
            @Override protected void afterHookedMethod(Param p){
                if(p.hasThrowable()||!enabled())return;
                Object view=Reflect.callMethod(p.thisObject,"l");
                if(view instanceof View container){
                    CloudMorphSurface shared=sessions.get(container);Motion motion=containerMotions.get(container);
                    boolean shown=(Boolean)p.args[0];
                    if(shared!=null&&(shown||motion==null&&!pendingEntries.containsKey(container)&&shared.current()!=null&&shared.current().progress()==0))shared.businessVisibility(shown);
                }
            }
        }));
        bind("clock-deopt",() -> Api102Runtime.deoptimizeCallers(Reflect.findClass(BASE+"engine.animatorengine.h",loader),"s","g"));
        bind("builder-deopt",() -> Api102Runtime.deoptimizeCallers(Reflect.findClass(BASE+"animatorscenes.B0",loader),"invoke"));
    }
    private static HookCallback sceneClock(){
        return new HookCallback(){
            @Override protected void afterHookedMethod(Param param){
                if(!(Reflect.getAdditionalInstanceField(param.thisObject,MORPH) instanceof Request request))return;
                Reflect.removeAdditionalInstanceField(param.thisObject,MORPH);
                if(param.hasThrowable()||!(param.getResult() instanceof Animator original)||!enabled()){releaseEntry(request.builder,true);return;}
                original.addListener(new Motion(request,original));
                ShadeHook.resourceHit("cloud-morph-native-lifecycle");
            }
        };
    }
    private static void installContentRevisions(ClassLoader loader) {
        String template="com.oplus.systemui.plugins.shared.template.wrapper.impl.u";
        // o commits new data; p also emits the cached data when native update
        // blocking ends. Compare the emitted StateFlow, not the cached model:
        // a blocked update has not changed the live content yet.
        for(String method:new String[]{"o","p"})bind("content-template-"+method,()->
            Api102Runtime.findAndHookMethod(template,loader,method,
                method.equals("o")?"com.oplus.systemui.plugins.shared.api.d":"kotlin.jvm.functions.Function1",new HookCallback(){
                    @Override protected void beforeHookedMethod(Param p){
                        if(!enabled())return;
                        try{p.setObjectExtra(MORPH+"-content",new ContentSnapshot(templateRevision(p.thisObject)));}
                        catch(Throwable error){ShadeHook.frameworkFailure("cloud-content-template-before",error);}
                    }
                    @Override protected void afterHookedMethod(Param p){
                        if(p.hasThrowable()||!enabled()||!(p.getObjectExtra(MORPH+"-content") instanceof ContentSnapshot before))return;
                        try{
                            Object revision=templateRevision(p.thisObject);
                            if(!Objects.equals(before.revision,revision)&&Reflect.getObjectField(p.thisObject,"j") instanceof View source)
                                layoutHandler.post(()->queueContentRevision(source,revision));
                        }catch(Throwable error){ShadeHook.frameworkFailure("cloud-content-template-after",error);}
                    }
                }));
        bind("content-seedling-finish",()->Api102Runtime.findAndHookMethod("com.oplus.systemui.livealert.seedling.origin.F",loader,
            "onStatusChanged",String.class,android.os.Bundle.class,new HookCallback(){
                @Override protected void afterHookedMethod(Param p){
                    if(p.hasThrowable()||!enabled()||!"EngineUpdateDataFinish".equals(p.args[0])||p.args[1]==null)return;
                    // The native callback also posts its final UI bookkeeping.
                    // Resolve this source on the same UI queue, after the engine
                    // has applied its data, rather than scanning descendant text.
                    layoutHandler.post(()->{
                        if(!enabled())return;
                        try{
                            Object model=Reflect.getObjectField(p.thisObject,"b");
                            Object revision=Reflect.getObjectField(model,"G");
                            // SeedlingUIData is mutable. Its native hash includes
                            // data bytes, rootNode, rawDataMap and remoteViewUIData;
                            // freeze that value so in-place updates remain visible.
                            if(revision!=null&&Reflect.callMethod(p.thisObject,"f",false) instanceof View source)
                                queueContentRevision(source,new EngineRevision(revision,revision.hashCode()));
                        }catch(Throwable error){ShadeHook.frameworkFailure("cloud-content-seedling-finish",error);}
                    });
                }
            }));
    }
    private static Object templateRevision(Object wrapper){return Reflect.callMethod(Reflect.getObjectField(wrapper,"m"),"getValue");}
    private static void queueContentRevision(View source,Object revision) {
        if(revision==null)return;
        if(Objects.equals(nativeContentRevisions.get(source),revision)){pendingContentRevisions.remove(source);return;}
        boolean scheduled=pendingContentRevisions.containsKey(source);pendingContentRevisions.put(source,revision);
        if(scheduled)return;
        layoutHandler.post(()->{
            Object latest=pendingContentRevisions.remove(source);
            if(latest==null||!enabled()||Objects.equals(nativeContentRevisions.get(source),latest))return;
            boolean matched=false;
            for(CloudMorphSurface shared:new ArrayList<>(sessions.values()))matched=shared.contentChangedForSource(source)||matched;
            if(matched){nativeContentRevisions.put(source,latest);ShadeHook.resourceHit("cloud-content-native-revision");}
        });
    }
    private static void bind(String key,Runnable action) {
        try {action.run();ShadeHook.hookRegistered("cloud-morph-"+key);}
        catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-"+key,error);}
    }
    private static boolean enabled() {
        HookConfig c=ShadeHook.snapshot();return c.enabled&&c.scopedCloud("cloud")&&c.cloudAnimationEnabled&&ValueAnimator.getDurationScale()>0f;
    }
    static boolean ownsContentSource(View source) {
        if(source==null||!enabled())return false;
        for(CloudMorphSurface shared:sessions.values())if(shared.ownsContentSource(source))return true;
        // App entry reserves the container before the new capsule is bound.
        for(Object node=source;node instanceof View view;node=view.getParent())
            if(pendingEntries.containsKey(view))return true;
        return false;
    }
    private static boolean capsuleOnly(Mode mode){return mode==Mode.CAPSULE_ENTER||mode==Mode.CAPSULE_UPDATE||mode==Mode.CAPSULE_HIDE;}
    private static boolean hiding(Mode mode){return mode==Mode.CAPSULE_HIDE||mode==Mode.CARD_HIDE;}
    private static boolean cardless(Mode mode){return capsuleOnly(mode)||mode==Mode.CARD_HIDE;}
    private static boolean closingToCapsule(Mode mode){return mode==Mode.NORMAL_CLOSE||mode==Mode.INSTANT_CLOSE;}
    private static Object dismissalWindow(Request request){
        // Delete scenes use different native builder fields, and may have
        // already removed their CardViews. Reuse the window that we opened.
        View container=resolveContainer(request);
        Motion motion=containerMotions.get(container);
        if(motion!=null&&!capsuleOnly(motion.request.mode))return motion.window;
        for(var entry:windowOwners.entrySet())if(entry.getValue()==container)return entry.getKey();
        return request.builder;
    }
    private static Target instantTarget(Object owner) {
        return owner instanceof View parent&&Reflect.callMethod(owner,"getInstantView") instanceof View view?new Target(view,parent,true):null;
    }
    private static void rememberAnchor(View container,boolean modern){
        View capsule=capsuleSurface(container,modern);
        if(capsule==null)return;
        captureCapsule(capsule);
        Frame frame=capsuleAnchors.get(capsule);
        if(frame!=null){
            capsuleAnchors.put(container,frame);
            if(modern)lastCapsules.put(container,new java.lang.ref.WeakReference<>(capsule));
        }
    }
    static View capsuleSurface(Object container) {return capsuleSurface(container,false);}
    private static View capsuleSurface(Object container,boolean modern) {
        if(miniSelected(container,modern)) {
            Object mini=Reflect.callMethod(container,"getMiniView");
            if(mini instanceof View view&&view.getWidth()>0&&view.getHeight()>0)return view;
        }
        Object capsule=Reflect.callMethod(container,"f",Reflect.getObjectField(container,modern?"m":"l"));
        return capsule instanceof View view?view:null;
    }
    private static boolean miniSelected(Object container) {return miniSelected(container,false);}
    private static boolean miniSelected(Object container,boolean modern) {
        if(modern)return Reflect.getObjectField(container,"n") instanceof Enum<?> state&&state.name().equals("MIN");
        if(container.getClass().getName().equals(BASE+"capsule.ui.view.CapsuleContainer")&&
            Reflect.getObjectField(container,"m") instanceof Enum<?> state)return state.name().equals("MIN");
        return Boolean.TRUE.equals(Reflect.callMethod(container,"j"));
    }
    private static View capsuleSurface(View container,Request request) {
        // e/m deliberately keep container.l on the old service until completion.
        // Their event viewmodel supplies the incoming service before that callback.
        if(request.goal!=null&&Boolean.TRUE.equals(request.goal.mini)&&Reflect.callMethod(container,"getMiniView") instanceof View mini)return mini;
        if(request.goal!=null&&request.goal.key!=null&&(Boolean.FALSE.equals(request.goal.mini)||!miniSelected(container))){
            Object target=Reflect.callMethod(container,"f",request.goal.key);
            return target instanceof View view?view:null;
        }
        return capsuleSurface(container);
    }
    private static CapsuleEndpoint endpoint(View container) {
        CapsuleEndpoint endpoint=capsuleEndpoints.get(container);
        if(endpoint==null)return null;
        Object key=Reflect.getObjectField(container,"l");
        // Keep a native graph's known endpoint through a late old-key/layout
        // callback, but release it for a genuinely new selection/measurement.
        if(miniSelected(container)
            ||endpoint.key!=null&&!endpoint.key.equals(key)&&!java.util.Objects.equals(endpoint.previousKey,key)
            ||endpoint.key==null&&capsuleSurface(container)!=endpoint.capsule){
            capsuleEndpoints.remove(container);return null;
        }
        int width=endpoint.width;
        int measured=endpoint.capsule.getMeasuredWidth();
        if(width>0&&(measured==width||measured!=endpoint.measuredWidth))width=0;
        CapsuleEndpoint updated=width==endpoint.width?endpoint:new CapsuleEndpoint(endpoint.capsule,endpoint.key,endpoint.previousKey,width,measured);
        if(width==0&&(endpoint.key==null||endpoint.key.equals(key)))capsuleEndpoints.remove(container);
        else if(updated!=endpoint)capsuleEndpoints.put(container,updated);
        return updated;
    }
    private static boolean visible(Target target) {
        return target!=null&&target.owner.isShown()&&target.view.isShown()&&target.view.isAttachedToWindow()
            &&target.view.getWidth()>0&&target.view.getHeight()>0;
    }
    private static Spec resolve(Request request) {
        Object scene=request.builder;ClassLoader loader=request.loader;
        boolean normal=request.mode==Mode.NORMAL_OPEN||request.mode==Mode.NORMAL_CLOSE;
        boolean opening=request.mode==Mode.NORMAL_OPEN||request.mode==Mode.INSTANT_OPEN||request.mode==Mode.BLANK_OPEN;
        Object window=cardless(request.mode)?null:request.window();
        Object root=window==null?null:Reflect.getObjectField(window,"g");
        ArrayList<Target> cards=new ArrayList<>();
        if(cardless(request.mode)) {
            // No card/window dependency for the first app-to-cloud entrance.
        } else if(normal) {
            Object container=root==null?null:Reflect.callMethod(root,"getCardContainer");
            if(request.nativeTargets!=null&&container instanceof View list)positionNativeCard(list);
            if(container!=null)for(Object card:(List<?>)Reflect.callMethod(container,"getCardViews"))if(card instanceof View v)cards.add(new Target(v,v,false));
        } else {
            Object secondary=Reflect.getObjectField(window,"h");
            Target primary=instantTarget(root==null?null:Reflect.callMethod(root,"getInstantContainer"));
            Target floating=instantTarget(secondary==null?null:Reflect.getObjectField(secondary,"r"));
            Target preferred=request.mode==Mode.INSTANT_OPEN?primary:floating;
            Target alternate=request.mode==Mode.INSTANT_OPEN?floating:primary;
            // p() can mount the live card in h.r while g still holds an empty/hidden placeholder.
            Target card=!visible(preferred)&&visible(alternate)?alternate:preferred!=null?preferred:alternate;
            if(card!=null)cards.add(card);
        }
        View container=resolveContainer(request);
        Object capsule=container==null?null:capsuleOnly(request.mode)?capsuleSurface(container,request):capsuleSurface(container,request.nativeTargets!=null);
        if(request.nativeTargets!=null&&capsule==null&&closingToCapsule(request.mode)){
            var previous=lastCapsules.get(container);
            View source=previous==null?null:previous.get();
            if(source!=null&&source.isAttachedToWindow())capsule=source;
        }
        // Removing the final service unbinds its CapsuleView before the native
        // CARD_DISAPPEAR graph starts. Its retained presentation and anchor own
        // dismissal; a live model is no longer a prerequisite for cleanup.
        if(capsule==null&&(hiding(request.mode)||closingToCapsule(request.mode))) {
            CloudMorphSurface retained=sessions.get(container);
            if(retained!=null&&retained.current()!=null)capsule=retained.capsuleSource();
        }
        ShadeHook.observed("cloud-morph-resolve","cards="+cards.size()+";container="+(container==null?"null":container.getClass().getSimpleName())+
            ";capsule="+(capsule==null?"null":capsule.getClass().getSimpleName()));
        if(capsule instanceof View v)return new Spec(v,container,cards,opening,loader);
        ShadeHook.observed("cloud-morph-skip","no active capsule: "+scene.getClass().getName());return null;
    }
    private static View resolveContainer(Request request) {
        if(request.nativeTargets!=null)return request.nativeTargets.container;
        Context context=(Context)Reflect.getObjectField(request.builder,"a");
        try {
            Class<?> manager=Reflect.findClass(BASE+"capsule.i",request.loader);
            Object companion=manager.getDeclaredField("e").get(null);
            Object host=Reflect.getObjectField(Reflect.callMethod(companion,"u",context),"c");
            return host!=null&&Reflect.callMethod(host,"l") instanceof View container?container:null;
        }catch(ReflectiveOperationException error){throw new IllegalStateException("C17 capsule unavailable",error);}
    }
    private static CloudMorphSurface newSession(View container,ClassLoader loader) {
        CloudMorphSurface body=new CloudMorphSurface(container,loader);
        Boolean shown=hostVisibility.get(container);
        if(shown!=null||shadeExpanded)body.hostVisibility(!shadeExpanded&&(shown==null||shown));
        return body;
    }
    private static void releaseEntry(Object builder,boolean resume) {
        for(View container:new ArrayList<>(pendingEntries.keySet())) {
            Request pending=pendingEntries.get(container);
            if(pending!=null&&pending.builder==builder){
                pendingEntries.remove(container);
                if(resume&&enabled())syncCapsule(container,pending.loader);
            }
        }
    }
    private static void stopCapsuleClock(View container) {
        ValueAnimator previous=capsuleClocks.remove(container);
        if(previous!=null)previous.cancel();
        capsuleGoals.remove(container);
    }
    private static Frame entrance(Frame goal){
        // A first app arrival grows from a centered point. Keep that entrance
        // separate from the width-only visibility hide of an existing capsule.
        // Native scene start supplies the handoff before showing its endpoint.
        return CloudVisibilityState.entrance(goal);
    }
    private static void syncCapsule(View container,ClassLoader loader) {
        if(!container.isAttachedToWindow()||!container.isShown())return;
        Motion moving=containerMotions.get(container);
        Request pending=pendingEntries.get(container);
        Request request=moving!=null&&!moving.closed?moving.request:pending;
        CapsuleEndpoint endpoint=request==null||!capsuleOnly(request.mode)?endpoint(container):null;
        View capsule=endpoint!=null?endpoint.capsule:request!=null&&capsuleOnly(request.mode)?capsuleSurface(container,request):capsuleSurface(container);
        if(capsule==null||capsule.getMeasuredWidth()<=0||capsule.getMeasuredHeight()<=0)return;
        CloudMorphSurface shared=sessions.get(container);
        if(shared!=null&&shared.disposed()){sessions.remove(container);shared=null;}
        captureCapsule(capsule,endpoint!=null?new CapsuleGoal(null,endpoint.width):request==null?null:request.goal);Frame goal=capsuleAnchors.get(capsule);
        if(goal==null)return;
        capsuleAnchors.put(container,goal);
        if(pending!=null){
            // Claim rendering at the first bound layout, before the host's deferred
            // graph starts. Otherwise native alpha/scale can reveal the endpoint first.
            if(shared==null&&pending.mode==Mode.CAPSULE_ENTER){
                shared=newSession(container,loader);sessions.put(container,shared);
                shared.bind(capsule,null,null,false);shared.frame(entrance(goal));shared.opacity(0);shared.show();
            }
            return;
        }
        if(shared!=null)shared.syncCapsule(capsule);
        if(moving!=null&&!moving.closed){moving.retargetCapsule(goal);return;}
        if(shared==null){
            shared=newSession(container,loader);sessions.put(container,shared);
            shared.bind(capsule,null,null,false);shared.frame(entrance(goal));shared.opacity(0);shared.show();
        }else if(shared.current()!=null&&shared.current().progress()!=0f)return;
        if(goal.equals(capsuleGoals.get(container))||goal.equals(shared.current()))return;
        stopCapsuleClock(container);
        HookConfig config=ShadeHook.snapshot();
        CloudMotion trajectory=new CloudMotion(shared.current()==null?entrance(goal):shared.current(),goal,velocities.get(container),config.cloudAnimationDuration,config.cloudAnimationCurve,
            goal.equals(cameraAnchor(container))?0:config.cloudAnimationBounce);
        CloudMorphSurface body=shared;float initialOpacity=body.opacity();
        ValueAnimator clock=ValueAnimator.ofFloat(0,1);clock.setDuration(config.cloudAnimationDuration);clock.setInterpolator(LINEAR);
        capsuleGoals.put(container,goal);capsuleClocks.put(container,clock);
        clock.addUpdateListener(a->{
            if(body.disposed()||!enabled()){stopCapsuleClock(container);return;}
            float fraction=((Number)a.getAnimatedValue()).floatValue();body.frame(trajectory.frame(fraction));body.opacity(mix(initialOpacity,1,CloudCardTiming.opacity(fraction)));velocities.put(container,trajectory.velocity(fraction));
        });
        clock.addListener(new AnimatorListenerAdapter(){
            @Override public void onAnimationEnd(Animator animator){
                if(capsuleClocks.get(container)!=clock)return;
                capsuleClocks.remove(container);capsuleGoals.remove(container);
                if(!body.disposed()){body.frame(goal);body.settle(false);}
            }
        });
        clock.start();ShadeHook.resourceHit("cloud-capsule-continuous-update");
    }
    static boolean ownsOutline(ViewOutlineProvider provider) {
        return provider!=null&&Boolean.TRUE.equals(Reflect.getAdditionalInstanceField(provider,MORPH));
    }
    private static float mix(float a,float b,float p){return a+(b-a)*p;}
    private static Frame withProgress(Frame frame,float progress){return new Frame(frame.x,frame.y,frame.width,frame.height,frame.radius,progress);}
    private static float[] location(View view) {
        int[] xy=new int[2];view.getLocationOnScreen(xy);
        return new float[]{xy[0]-view.getTranslationX()-view.getPivotX()*(1f-view.getScaleX()),
            xy[1]-view.getTranslationY()-view.getPivotY()*(1f-view.getScaleY())};
    }
    private static void captureCapsule(View view) {
        captureCapsule(view,null);
    }
    static Frame capsuleAnchor(View view){return capsuleAnchors.get(view);}
    static Frame cameraAnchor(View container){return cameraAnchors.get(container);}
    private static void captureCapsule(View view,CapsuleGoal goal) {
        if(view.getParent() instanceof View container) {
            Frame camera=cameraAnchor(container);
            if(camera!=null&&view==Reflect.callMethod(container,"getMiniView")){
                capsuleAnchors.put(view,camera);return;
            }
        }
        int width=goal!=null&&goal.width>0?goal.width:view.getMeasuredWidth();
        int height=view.getMeasuredHeight();
        if(width<=0||height<=0){capsuleAnchors.remove(view);return;}
        // Measurement is the native destination even when s/t preserve old layout
        // bounds for the whole native transition. Keep its centered layout anchor.
        float[] xy=location(view);
        float centerX=xy[0]+view.getWidth()/2f,centerY=xy[1]+view.getHeight()/2f;
        if(view.getWidth()<=0||view.getHeight()<=0){
            if(!(view.getParent() instanceof View parent)||parent.getMeasuredWidth()<=0||parent.getMeasuredHeight()<=0){capsuleAnchors.remove(view);return;}
            float[] at=location(parent);centerX=at[0]+parent.getMeasuredWidth()/2f;centerY=at[1]+parent.getMeasuredHeight()/2f;
        }
        HookConfig config=ShadeHook.snapshot();
        float radius=config.cloudArea.cornerEnabled?config.cloudArea.corner*view.getResources().getDisplayMetrics().density:height/2f;
        capsuleAnchors.put(view,new Frame(centerX-width/2f,centerY-height/2f,width,height,Math.min(radius,Math.min(width,height)/2f),0f));
    }
    static Frame cardFrame(View card,List<View> group,ClassLoader loader) {
        float[] xy=location(card);float dx=0,dy=0;
        HookConfig config=ShadeHook.snapshot();float density=card.getResources().getDisplayMetrics().density;
        if(config.cloudCardPositionEnabled&&!(card.getParent() instanceof View parent&&Reflect.getAdditionalInstanceField(parent,"thunder.native-card-offset")!=null)){
            float left=xy[0],top=xy[1],right=left+card.getWidth(),bottom=top+card.getHeight();
            for(View peer:group){float[] at=location(peer);left=Math.min(left,at[0]);top=Math.min(top,at[1]);right=Math.max(right,at[0]+peer.getWidth());bottom=Math.max(bottom,at[1]+peer.getHeight());}
            var display=card.getResources().getDisplayMetrics();
            dx=Math.max(-left,Math.min(display.widthPixels-right,config.cloudCardOffsetX*density));
            dy=Math.max(-top,Math.min(display.heightPixels-bottom,config.cloudCardOffsetY*density));
        }
        float radius;
        try {
            CloudHook.beginNativeCorners();
            Object corners=CloudHook.cornerDefaults(loader);
            radius=((Number)Reflect.callMethod(corners,"e")).floatValue();
        }catch(ReflectiveOperationException error){throw new IllegalStateException(error);}
        finally{CloudHook.endNativeCorners();}
        radius=CloudSurfacePolicy.radius(card.getWidth(),card.getHeight(),radius,config.cloudCardArea.cornerEnabled,config.cloudCardArea.corner,density);
        return new Frame(xy[0]+dx,xy[1]+dy,card.getWidth(),card.getHeight(),radius,1);
    }
    private static final class Surface {
        final View view,owner;
        final Frame capsule,expanded,start,startVelocity;
        final int index;
        float startOpacity;
        final float targetOpacity;
        float phaseStart,phaseEnd;
        CloudMotion trajectory;
        Frame target;
        final CloudMorphSurface shared;
        final boolean cardTransition,widthOnlyHide,terminal;
        Frame current;
        Surface(Target nativeTarget,Spec spec,Frame capsule,Mode mode,int index,List<View> group,Frame leadExpanded) {
            view=nativeTarget==null?null:nativeTarget.view;owner=nativeTarget==null?null:nativeTarget.owner;this.capsule=capsule;this.index=index;
            cardTransition=!capsuleOnly(mode);
            terminal=mode==Mode.CARD_HIDE;
            expanded=view!=null?cardFrame(view,group,spec.loader):capsule;
            CloudMorphSurface stale=sessions.get(spec.container);
            if(stale!=null&&stale.disposed())sessions.remove(spec.container);
            CloudMorphSurface lead=sessions.computeIfAbsent(spec.container,key->newSession(spec.container,spec.loader));
            shared=index==0?lead:lead.cardLayer(view);
            if(mode!=Mode.CARD_HIDE)shared.cardGroup(group);
            boolean presentationHandoff=hiding(mode)||mode==Mode.CAPSULE_ENTER&&shared.capsuleEntryHandoff();
            Frame previous=presentationHandoff?shared.presentation():shared.current();
            Frame camera=cameraAnchor(spec.container);
            widthOnlyHide=hiding(mode)&&camera==null&&(previous==null||previous.progress()==0f);
            float previousOpacity=presentationHandoff?shared.presentationOpacity():shared.opacity();
            Frame logicalVelocity=velocities.get(index==0?spec.container:view);
            // A visibility gate changes both the visible form and its velocity.
            // Snapshot both before ownership resets its phase; a logical zero
            // here would visibly brake an already moving outline at handoff.
            Frame inherited=presentationHandoff?shared.presentationVelocity(logicalVelocity):logicalVelocity;
            startVelocity=widthOnlyHide&&inherited!=null?
                new Frame(-inherited.width/2f,0,inherited.width,0,inherited.radius,0):inherited;
            shared.capsuleEntryPresentation(mode==Mode.CAPSULE_ENTER&&presentationHandoff);
            shared.capsuleHideOwned(hiding(mode));
            shared.capsuleMotionOwned(mode==Mode.CAPSULE_ENTER||hiding(mode));
            shared.contentMotionOwned(true);
            Frame enter=entrance(capsule);
            Frame behind=expanded;
            if(index>0){
                behind=new Frame(leadExpanded.x+leadExpanded.width*.02f,leadExpanded.y+8f,leadExpanded.width*.96f,leadExpanded.height*.96f,expanded.radius,1);
            }
            start=previous!=null?previous:index>0?(spec.opening?behind:expanded):capsuleOnly(mode)?(mode==Mode.CAPSULE_ENTER?enter:capsule):spec.opening?capsule:expanded;
            // A delete can interrupt card contraction. Preserve all of that
            // form's channels until it reaches the hidden capsule; width-only
            // folding is valid only when the starting form is already a capsule.
            target=index>0?(spec.opening?expanded:behind):hiding(mode)?(camera!=null?camera:CloudVisibilityState.hidden(widthOnlyHide?start:capsule)):spec.opening?expanded:capsule;
            startOpacity=previous==null?(index>0&&spec.opening||mode==Mode.CAPSULE_ENTER?0:1):previousOpacity;
            targetOpacity=index>0&&!spec.opening||hiding(mode)?0:1;
            if(view!=null||previous==null)shared.bind(spec.capsule,view,owner,nativeTarget!=null&&nativeTarget.instant);
            else if(!hiding(mode))shared.syncCapsule(spec.capsule);
        }
        void acquire(boolean opening){shared.beginTransition(cardTransition,opening);shared.show();}
        void frame(Frame frame){current=frame;shared.frame(frame);}
        void restore(boolean opening,boolean cancelled){
            if(!cancelled&&!terminal){
                shared.capsuleMotionOwned(false);
                shared.capsuleHideOwned(false);
                // The native switch graph may still be resetting wrapper/item
                // transforms. Keep the independent content's coordinate owner.
                shared.contentMotionOwned(true);
                if(index==0||opening)shared.settle(opening);
            }
        }
    }
    /** Native timeline owns mounting/events. Only the last visual state before draw is ours. */
    private static final class Motion extends AnimatorListenerAdapter implements ViewTreeObserver.OnPreDrawListener {
        final Request request;
        final Animator original;
        final ValueAnimator clock=ValueAnimator.ofFloat(0f,1f);
        final ArrayList<Surface> surfaces=new ArrayList<>();
        final Map<ViewTreeObserver,Boolean> observers=new IdentityHashMap<>();
        final Runnable awaitLayout=this::awaitLayout;
        final Runnable releaseTimeout=()->finish(true);
        final Object contentRevision=new Object();
        final Object window;
        final java.util.LinkedHashMap<String,Object[]> deferred=new java.util.LinkedHashMap<>();
        final int curve,bounce,duration;
        final boolean appArrival;
        View container;
        Spec spec;
        boolean closed,started,nativeEnded,visualEnded,retargeting,inheritPhase,waitingForSurface,returningToHost;
        int attempts;
        float progress,nativeExcursionWidth,arrivalPhase;
        float renderedProgress=Float.NaN;
        Motion(Request request,Animator original) {
            this.request=request;this.original=original;
            Object scene=Reflect.callMethod(request.builder,"f");
            appArrival=scene instanceof Enum<?> type&&(type.name().equals("APP_TO_CAPSULE")||type.name().equals("APP_TO_CAPSULE_WITH_NONE"));
            window=request.window();
            HookConfig config=ShadeHook.snapshot();duration=config.cloudAnimationDuration;curve=config.cloudAnimationCurve;bounce=config.cloudAnimationBounce;
            clock.setDuration(duration);clock.setInterpolator(LINEAR);
            clock.addUpdateListener(a -> {
                if(closed)return;
                progress=((Number)a.getAnimatedValue()).floatValue();
                render();
            });
            clock.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator ignored){
                    if(closed||retargeting)return;visualEnded=true;
                    try{if(request.mode!=Mode.CARD_HIDE)for(Surface surface:surfaces)surface.shared.settleInput(spec.opening);}
                    catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-input-settle",error);finish(true);return;}
                    releaseDeferred();
                    if(nativeEnded)finish(false);
                }
            });
        }
        void watch(View view) {
            ViewTreeObserver observer=view.getViewTreeObserver();
            if(observer.isAlive()&&observers.put(observer,true)==null)observer.addOnPreDrawListener(this);
        }
        void watchHosts() {
            if(cardless(request.mode))return;
            Object root=window==null?null:Reflect.getObjectField(window,"g");if(root instanceof View view)watch(view);
            Object secondary=Reflect.getObjectField(window,"h");
            if(secondary!=null&&Reflect.getObjectField(secondary,"r") instanceof View view)watch(view);
        }
        boolean prepare() {
            spec=resolve(request);
            if(spec==null)return false;
            CloudMorphSurface retained=sessions.get(spec.container);
            boolean retainedClose=closingToCapsule(request.mode)&&retained!=null&&retained.current()!=null;
            if(!hiding(request.mode)&&!retainedClose&&!spec.capsule.isAttachedToWindow()){ShadeHook.observed("cloud-morph-block","capsule detached");return false;}
            watch(spec.container);
            boolean useSourceAnchor=capsuleOnly(request.mode)||closingToCapsule(request.mode)&&miniSelected(spec.container,request.nativeTargets!=null);
            if(useSourceAnchor)captureCapsule(spec.capsule,request.goal);
            Frame capsule=useSourceAnchor?capsuleAnchors.get(spec.capsule):capsuleAnchors.get(spec.container);
            if(capsule==null)capsule=capsuleAnchors.get(spec.capsule);
            if(capsule==null){captureCapsule(spec.capsule);capsule=capsuleAnchors.get(spec.capsule);}
            if(capsule==null){ShadeHook.observed("cloud-morph-block","capsule anchor missing;size="+spec.capsule.getWidth()+"x"+spec.capsule.getHeight());return false;}
            if(retainedClose) {
                List<Target> ready=spec.cards.stream().filter(Motion::laidOut).toList();
                spec=new Spec(spec.capsule,spec.container,ready,false,spec.loader);
            }else if(!cardless(request.mode)&&(spec.cards.isEmpty()||spec.cards.stream().anyMatch(target->!laidOut(target)))){
                ShadeHook.observed("cloud-morph-block","card targets not ready");return false;
            }
            if(appArrival) {
                var resources=spec.capsule.getResources();
                nativeExcursionWidth=16f*resources.getDisplayMetrics().density;
                int id=resources.getIdentifier("capsule_appear_extra_expansion_width","dimen","com.oplus.systemui.plugins");
                if(id!=0)try{nativeExcursionWidth=resources.getDimensionPixelSize(id);}
                catch(android.content.res.Resources.NotFoundException ignored){ }
            }
            stopCapsuleClock(spec.container);
            if(capsuleOnly(request.mode)){
                if(request.goal!=null)capsuleEndpoints.put(spec.container,new CapsuleEndpoint(spec.capsule,request.goal.key,
                    (String)Reflect.getObjectField(spec.container,"l"),request.goal.width,spec.capsule.getMeasuredWidth()));
                else capsuleEndpoints.remove(spec.container);
            }
            Motion prior=containerMotions.get(spec.container);
            Motion previous=windows.get(window);
            boolean continuing=inheritPhase||prior!=null&&prior.started&&!prior.visualEnded;
            // A capsule replacement no longer needs the native card window.
            // Its pending hide/removal must survive the old visual owner; only a
            // new opening may discard cleanup that would hide the reopened card.
            replace(prior);
            if(previous!=prior)replace(previous);
            windows.put(window,this);
            containerMotions.put(spec.container,this);
            awaitingMotions.remove(spec.container,this);
            pendingEntries.remove(spec.container);
            if(!capsuleOnly(request.mode)){
                windowOwners.entrySet().removeIf(entry->entry.getValue()==spec.container&&entry.getKey()!=window);
                windowOwners.put(window,spec.container);
            }
            List<View> group=spec.cards.stream().map(Target::view).toList();
            if(retained!=null&&request.mode!=Mode.CARD_HIDE)retained.retainCards(group.subList(Math.min(1,group.size()),group.size()));
            if(spec.cards.isEmpty())surfaces.add(new Surface(null,spec,capsule,request.mode,0,group,null));
            for(Target target:spec.cards) {
                Motion targetMotion=active.get(target.view);
                if(targetMotion!=null&&targetMotion!=this)targetMotion.finish(true,true,true);
                surfaces.add(new Surface(target,spec,capsule,request.mode,surfaces.size(),group,
                    surfaces.isEmpty()?null:surfaces.get(0).expanded));
            }
            for(Surface surface:surfaces) {
                if(surface.view!=null){active.put(surface.view,this);watch(surface.view);}surface.acquire(spec.opening);
                if(request.mode==Mode.CARD_HIDE)surface.shared.dismissInput();
                if(request.mode!=Mode.CAPSULE_HIDE&&request.mode!=Mode.CAPSULE_UPDATE)surface.shared.textSceneChanged(contentRevision);
                else if(request.mode==Mode.CAPSULE_UPDATE)surface.shared.contentChanged();
            }
            Surface primary=surfaces.get(0);
            for(Surface surface:surfaces){
                surface.phaseStart=continuing?0:CloudCardTiming.start(spec.opening,surface.index,surfaces.size());
                surface.phaseEnd=continuing?1:CloudCardTiming.end(spec.opening,surface.index,surfaces.size());
                float span=surface.phaseEnd-surface.phaseStart;
                Frame from=surface.index==0?surface.start:withProgress(surface.start,surface.startOpacity);
                Frame to=surface.index==0?surface.target:withProgress(surface.target,surface.targetOpacity);
                Frame velocity=surface.shared.transitionVelocity(surface.start,surface.startVelocity);
                if(surface.widthOnlyHide&&velocity!=null)
                    velocity=CloudVisibilityState.velocityForWidth(surface.start,surface.start,velocity);
                surface.trajectory=createTrajectory(from,to,velocity,Math.max(1,Math.round(duration*span)),!appArrival&&continuing||surface.shared.capsuleEntryClosedHandoff(),0);
            }
            started=true;
            if(request.nativeTargets!=null){
                long longest=Math.max(duration,original.getTotalDuration());
                layoutHandler.postDelayed(releaseTimeout,Math.round(Math.min(3000L,longest)*ValueAnimator.getDurationScale())+250L);
            }
            if(request.nativeTargets!=null&&retained==null){
                waitingForSurface=true;
                render();
                if(!closed)primary.shared.afterFirstFrame(this::startMorph);
            }else clock.start();
            ShadeHook.observed("cloud-morph-geometry",Math.round(primary.start.width)+"x"+Math.round(primary.start.height)+" -> "+
                Math.round(primary.target.width)+"x"+Math.round(primary.target.height));
            ShadeHook.resourceHit("cloud-continuous-morph");
            ShadeHook.resourceHit("cloud-morph-started");
            return true;
        }
        private void startMorph(){
            if(closed||!waitingForSurface||containerMotions.get(container)!=this)return;
            waitingForSurface=false;
            try{
                if(!enabled()||nativeEnded){finish(true);return;}
                for(Surface surface:surfaces)surface.shared.suppressNative();
                clock.start();
            }catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-first-frame",error);finish(true);}
        }
        private static boolean laidOut(Target target){return target.view.isAttachedToWindow()&&target.view.getWidth()>0&&target.view.getHeight()>0;}
        private void replace(Motion previous) {
            if(previous==null||previous==this)return;
            boolean sameWindow=previous.window==window&&!capsuleOnly(request.mode);
            if(sameWindow&&!spec.opening)deferred.putAll(previous.deferred);
            if(request.nativeTargets==null&&sameWindow&&spec.opening&&!previous.spec.opening&&!previous.nativeEnded)previous.guardLateClose();
            previous.finish(true,true,!sameWindow);
        }
        private void guardLateClose() {
            var guarded=supersededCloses.computeIfAbsent(window,key->java.util.Collections.newSetFromMap(new IdentityHashMap<>()));
            guarded.add(this);
            original.addListener(new AnimatorListenerAdapter(){
                @Override public void onAnimationEnd(Animator animation){
                    animation.removeListener(this);
                    layoutHandler.post(()->{
                        guarded.remove(Motion.this);
                        if(guarded.isEmpty())supersededCloses.remove(window,guarded);
                    });
                }
            });
        }
        private CloudMotion createTrajectory(Frame from,Frame to,Frame velocity,int remaining,boolean preserveZeroVelocity,float eventStart) {
            return appArrival?CloudMotion.arrival(from,to,velocity,remaining,curve,bounce,preserveZeroVelocity,nativeExcursionWidth,eventStart):
                new CloudMotion(from,to,velocity,remaining,curve,hiding(request.mode)||to.equals(cameraAnchor(spec.container))?0:bounce,0,preserveZeroVelocity);
        }
        void retargetCapsule(Frame goal){
            if(!started||spec.opening||hiding(request.mode)||surfaces.isEmpty())return;
            Surface surface=surfaces.get(0);
            Frame current=surface.shared.current();
            if(goal.equals(surface.target)||current==null)return;
            surface.target=goal;
            float eventStart=visualEnded?1:arrivalPhase+(1-arrivalPhase)*progress;
            arrivalPhase=eventStart;
            for(Surface item:surfaces){
                Frame presented=item.shared.current();
                if(presented==null)continue;
                item.startOpacity=item.shared.opacity();
                Frame from=item.index==0?presented:withProgress(presented,item.startOpacity);
                Frame to=item.index==0?item.target:withProgress(item.target,item.targetOpacity);
                // A late measurement after arrival settles must not replay that
                // event. During arrival, keep its original clock through retargets.
                item.trajectory=createTrajectory(from,to,velocities.get(item.index==0?spec.container:item.view),duration,!appArrival||item.shared.capsuleEntryClosedHandoff(),eventStart);
                item.phaseStart=0;item.phaseEnd=1;
            }
            // A new target changes force, never spring stiffness. Squeezing the
            // response into the old deadline causes arbitrarily high acceleration
            // on a late layout. Identical layouts returned above do not restart it.
            retargeting=true;clock.cancel();retargeting=false;
            visualEnded=false;progress=0;renderedProgress=Float.NaN;clock.start();render();
            ShadeHook.resourceHit("cloud-morph-layout-retarget");
        }
        void render() {
            if(closed||!started)return;
            try {
                if(!enabled()){finish(true);return;}
                for(Surface surface:surfaces)if(surface.shared.disposed()){finish(true,request.nativeTargets==null);return;}
                // Several native roots can traverse after the same animation
                // tick. Reassert hiding without replaying every peer's geometry,
                // material and input-region work at an unchanged clock position.
                if(progress==renderedProgress){
                    if(request.nativeTargets==null)for(Surface surface:surfaces)surface.shared.suppressNative();
                    return;
                }
                CloudMorphSurface batchRoot=surfaces.get(0).shared;
                batchRoot.beginFrameBatch();
                try {
                    for(int i=0;i<surfaces.size();i++) {
                        Surface surface=surfaces.get(i);
                        float phase=CloudCardTiming.fraction(progress,surface.phaseStart,surface.phaseEnd);
                        Frame presented=surface.trajectory.frame(phase);
                        Frame velocity=surface.trajectory.velocity(phase);
                        if(surface.widthOnlyHide) {
                            // A width-only exit keeps its end caps. Interpolating
                            // radius toward the final sliver would square the body
                            // long before its width reaches the capsule's height.
                            velocity=CloudVisibilityState.velocityForWidth(surface.start,presented,velocity);
                            presented=CloudVisibilityState.shapeForWidth(surface.start,presented);
                            presented=new Frame(surface.start.x+(surface.start.width-presented.width)/2,
                                surface.start.y,presented.width,surface.start.height,presented.radius,presented.progress);
                            velocity=new Frame(-velocity.width/2,0,velocity.width,0,velocity.radius,velocity.progress);
                        }
                        if(i==0){
                            surface.frame(presented);
                            float fade=CloudCardTiming.opacity(phase);
                            surface.shared.opacity(hiding(request.mode)?surface.startOpacity*Math.min(1f,4f*(1f-fade)):
                                mix(surface.startOpacity,surface.targetOpacity,fade));
                        }else{
                            // Followers emerge from and gather beneath the moving first
                            // card. Its current form is their anchor throughout contraction.
                            float reveal=presented.progress();
                            surface.shared.opacity(reveal);
                            surface.frame(CloudCardTiming.follower(surfaces.get(0).current,surfaces.get(0).expanded,surface.expanded,reveal));
                        }
                        velocities.put(i==0?spec.container:surface.view,velocity);
                    }
                }finally{batchRoot.endFrameBatch();}
                renderedProgress=progress;

            } catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-frame",error);finish(true);}
        }
        @Override public void onAnimationStart(Animator ignored) {
            try {
                container=resolveContainer(request);
                if(request.mode==Mode.CARD_HIDE){
                    CloudMorphSurface shared=sessions.get(container);
                    if(shared==null||shared.current()==null||!windowOwners.containsKey(window)){
                        supersededCloses.remove(window);windowOwners.remove(window);
                        closed=true;original.removeListener(this);return;
                    }
                    shared.dismissInput();
                }
                if(capsuleOnly(request.mode)) {
                    CloudMorphSurface shared=sessions.get(container);
                    Motion owner=containerMotions.get(container);
                    Motion waiting=awaitingMotions.get(container);
                    boolean deleting=request.mode!=Mode.CAPSULE_ENTER&&owner!=null&&owner.request.mode==Mode.CARD_HIDE;
                    if((waiting!=null&&!capsuleOnly(waiting.request.mode))||shared!=null&&(shared.keepsCardPresentation()||deleting)) {
                        // The native capsule model also updates while its card is open.
                        // Observe its content, but leave visual/input ownership with the
                        // card graph, including a terminal button deletion. Native
                        // lifecycle and callbacks still run normally.
                        View capsule=capsuleSurface(container,request);
                        if(shared!=null){if(capsule!=null)shared.syncCapsule(capsule);shared.contentChanged();}
                        releaseEntry(request.builder,false);
                        closed=true;original.removeListener(this);
                        ShadeHook.resourceHit("cloud-morph-card-kept-for-capsule-update");return;
                    }
                }
                if(container!=null){
                    Motion waiting=awaitingMotions.put(container,this);
                    if(waiting!=null&&waiting!=this)waiting.finish(true,true);
                }
                if(closingToCapsule(request.mode)||request.mode==Mode.CARD_HIDE)supersededCloses.remove(window);
                Motion previous=windows.get(window);
                inheritPhase=previous!=null&&previous.started&&!previous.visualEnded;
                running.put(this,true);
                ShadeHook.resourceHit("cloud-morph-native-start");
                watchHosts();
                if(!prepare())layoutHandler.postDelayed(awaitLayout,16L);
            } catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-start",error);finish(true);}
        }
        void awaitLayout() {
            if(closed||started)return;
            try {
                if(!enabled()){finish(true);return;}
                if(prepare())return;
                if(++attempts>=(request.nativeTargets==null?32:3)) {
                    ShadeHook.observed("cloud-morph-skip","native target not available; host animation retained");
                    finish(true);return;
                }
                layoutHandler.postDelayed(awaitLayout,16L);
            } catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-layout",error);finish(true);}
        }
        @Override public boolean onPreDraw() {
            if(closed)return true;
            ShadeHook.resourceHit("cloud-morph-predraw");
            try {
                if(!started) {
                    if(prepare())layoutHandler.removeCallbacks(awaitLayout);
                } else render();
            } catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-predraw",error);finish(true);}
            return true;
        }
        @Override public void onAnimationCancel(Animator ignored){
            // The native condition graph can cancel its own clock before our duration.
            // Only a NEW scene may retarget the shared body; native cancel is not a visual endpoint.
            nativeEnded=true;
            if(waitingForSurface||!started||visualEnded)finish(waitingForSurface||!started);
        }
        @Override public void onAnimationEnd(Animator ignored){
            nativeEnded=true;
            ShadeHook.observed("cloud-morph-native-end","progress="+progress+";duration="+duration+"ms");
            if(waitingForSurface||!started||visualEnded)finish(waitingForSurface);
        }
        void finish(boolean cancelled){finish(cancelled,false);}
        void finish(boolean cancelled,boolean superseded){finish(cancelled,superseded,false);}
        private void releaseDeferred(){
            for(var entry:deferred.entrySet())try {Reflect.callMethod(window,entry.getKey(),entry.getValue());}
            catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-window-release",error);}
            deferred.clear();
        }
        void finish(boolean cancelled,boolean superseded,boolean releaseWindow) {
            if(closed)return;
            if(!cancelled&&request.nativeTargets!=null&&started&&visualEnded){
                if(returningToHost)return;
                returningToHost=true;
                try{
                    surfaces.get(0).shared.returnToHost(spec.opening,()->{
                        if(!closed&&containerMotions.get(container)==this)release(false,false,false);
                    });
                    return;
                }catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-return",error);}
            }
            release(cancelled,superseded,releaseWindow);
        }
        private void release(boolean cancelled,boolean superseded,boolean releaseWindow) {
            ArrayList<int[]> visibility=new ArrayList<>();
            if(request.nativeTargets==null)for(Surface surface:surfaces)visibility.add(new int[]{surface.view==null?View.VISIBLE:surface.view.getVisibility(),surface.owner==null?View.VISIBLE:surface.owner.getVisibility()});
            if(!cancelled&&started){progress=1f;render();}
            if(closed)return;
            closed=true;running.remove(this);
            awaitingMotions.remove(container,this);
            releaseEntry(request.builder,false);
            if(spec!=null&&containerMotions.get(spec.container)==this)containerMotions.remove(spec.container);layoutHandler.removeCallbacks(awaitLayout);
            if(windows.get(window)==this)windows.remove(window);
            layoutHandler.removeCallbacks(releaseTimeout);
            original.removeListener(this);clock.cancel();
            for(ViewTreeObserver observer:observers.keySet())if(observer.isAlive())observer.removeOnPreDrawListener(this);
            observers.clear();
            for(int i=0;i<surfaces.size();i++) {
                Surface surface=surfaces.get(i);
                if(active.get(surface.view)==this)active.remove(surface.view);
                if(request.nativeTargets!=null)continue;
                try {surface.restore(spec.opening,cancelled);}
                catch(Throwable error){ShadeHook.frameworkFailure("cloud-morph-restore",error);}
                finally {
                    if(surface.view!=null)surface.view.setVisibility(visibility.get(i)[0]);if(surface.owner!=null)surface.owner.setVisibility(visibility.get(i)[1]);
                }
            }
            if(!superseded&&request.nativeTargets!=null&&containerMotions.get(container)==null){
                CloudMorphSurface shared=sessions.remove(container);
                velocities.remove(container);
                for(Surface surface:surfaces)if(surface.view!=null)velocities.remove(surface.view);
                windowOwners.remove(window,container);
                if(shared!=null)shared.dispose();
            }else if(request.nativeTargets==null&&!superseded&&(cancelled||!started&&!capsuleOnly(request.mode))){
                CloudMorphSurface shared=sessions.get(container);if(shared!=null)shared.dispose();
            }
            if(cancelled&&(!superseded||releaseWindow)){supersededCloses.remove(window);windowOwners.remove(window);}
            if(!superseded||releaseWindow)releaseDeferred();else deferred.clear();
            if(!cancelled&&hiding(request.mode))for(Surface surface:surfaces)surface.shared.dispose();
        }
    }
    static void forget(View container,CloudMorphSurface surface) {
        if(sessions.get(container)!=surface)return;
        sessions.remove(container);stopCapsuleClock(container);
        // Screen-off/detach can stop display ticks. Release the owner now,
        // rather than waiting for render() to notice its disposed surface.
        Motion motion=containerMotions.get(container);
        if(motion!=null)motion.finish(true,true,true);
        Motion waiting=awaitingMotions.get(container);
        if(waiting!=null)waiting.finish(true,true,true);
        velocities.remove(container);pendingEntries.remove(container);capsuleEndpoints.remove(container);
        for(Object window:new ArrayList<>(windowOwners.keySet()))if(windowOwners.get(window)==container){
            windowOwners.remove(window);supersededCloses.remove(window);
        }
    }
    static void refresh() {
        if(enabled()){for(CloudMorphSurface shared:new ArrayList<>(sessions.values()))shared.refreshStyle();return;}
        for(View container:new ArrayList<>(capsuleClocks.keySet()))stopCapsuleClock(container);
        for(Motion motion:new ArrayList<>(running.keySet()))motion.finish(true);
        for(CloudMorphSurface shared:new ArrayList<>(sessions.values()))shared.dispose();
        sessions.clear();pendingEntries.clear();capsuleEndpoints.clear();supersededCloses.clear();windowOwners.clear();
        pendingContentRevisions.clear();nativeContentRevisions.clear();
    }
}
