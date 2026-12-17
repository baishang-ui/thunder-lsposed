package io.github.baishangui.thunder;

import android.os.Bundle;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import com.oplus.systemui.statusbar.notification.view.GroupOverlayContainerView;
import com.oplusos.systemui.common.blurability.*;
import com.oplusos.systemui.common.blurability.drawable.AutoBlurDrawable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Replays the firmware's row-radius feedback and separate stack background consumers. */
public final class NotificationExpansionCheck {
    static final String B="com.oplusos.systemui.common.blurability.";
    static final String STACK=B+"platformblur.MultiPlatformBlurHelper#<init>";
    static final String DRAW=B+"platformblur.PlatformBlurDrawable#applyBlurConfig";
    static final ArrayList<String> failures=new ArrayList<>();
    static int count;
    static void check(boolean ok,String label) {
        count++;System.out.println((ok?"PASS: ":"FAIL: ")+label);
        if(!ok)failures.add(label);
    }
    public static final class Row extends com.android.systemui.statusbar.notification.row.ExpandableNotificationRow {
        public float top=1f,bottom=1f;
        public int refreshed;
        public float getTopRoundness(){return top;}
        public float getBottomRoundness(){return bottom;}
        public void applyRoundnessAndInvalidate(){refreshed++;}
    }
    public static final class StackHelper {
        public View view;
        public Map<Integer,BlurConfig> configMap=new LinkedHashMap<>();
        public int applied;
        public void applyBlurConfig(){applied++;}
    }
    static final class BlurTypeBlendWallpaper {}
    static final class GroupController {
        public void flushBackground(View view,Row row,String reason) {
            ((AutoBlurDrawable)view.getBackground()).defaultDrawable=new GradientDrawable();
        }
    }
    static BlurConfig config() {
        BlurConfig c=new BlurConfig();c.platformMixConfig=QsTintCheck.multi(0x88998877);return c;
    }
    static HookCallback.Param before(String key,Object owner,Object... args)throws Throwable {
        HookCallback.Param p=CloudCheck.param(owner,null,args);
        HookCallback callback=Api102Runtime.callbacks.get(key);
        if(callback!=null)callback.before(p);
        return p;
    }
    static void after(String key,HookCallback.Param p)throws Throwable {
        HookCallback callback=Api102Runtime.callbacks.get(key);
        if(callback!=null)callback.after(p);
    }
    static void checkGroupOverlay(Bundle settings,Row row,NotificationStyleCheck.Manager manager)throws Throwable {
        String request=NotificationStyleCheck.M+"requireBlurProxyForView";
        String apply=B+"ViewBlurProxy#applyConfigToPlatformBlur";
        String draw=GroupOverlayContainerView.class.getName()+"#onDraw";
        View children=new View();children.parent=row;
        GroupOverlayContainerView overlay=new GroupOverlayContainerView();overlay.parent=children;
        View menu=new View();menu.parent=children;
        BlurConfig menuConfig=config();Object menuMix=menuConfig.platformMixConfig;
        ViewBlurProxy menuProxy=new ViewBlurProxy(menuConfig);
        CloudCheck.after(request,manager,menuProxy,menu,NotificationStyleCheck.CardType.MENU,1f,null);
        HookCallback.Param frame=before(apply,menuProxy);
        check(menuProxy.applied==0&&menuConfig.platformMixConfig==menuMix&&menuConfig.blurRadius==0,
            "ordinary MENU inside a notification remains native");
        after(apply,frame);
        BlurConfig group=config();Object nativeMix=group.platformMixConfig;
        ViewBlurProxy proxy=new ViewBlurProxy(group);
        float radius=13*overlay.getResources().getDisplayMetrics().density;
        for(float alpha:new float[]{1f,.5f,0f,.5f,1f}) {
            overlay.setAlpha(alpha);
            CloudCheck.after(request,manager,proxy,overlay,NotificationStyleCheck.CardType.MENU,1f,null);
            frame=before(apply,proxy);
            var mix=(BlurMixConfig.BlurMixMultiWithShader)group.platformMixConfig;
            check(group.blurRadius==73&&mix.foregroundShaderParam.topLayerColor==0x416688aa&&overlay.getAlpha()==alpha,
                "group MENU matches notification material without changing transition alpha="+alpha);
            check(group.leftTopCornerRadius==radius&&group.leftBottomCornerRadius==radius*.5f&&
                overlay.topCornerRadius==radius&&overlay.bottomCornerRadius==radius*.5f,
                "group outline and material follow the summary row fractions");
            after(apply,frame);
        }
        check(proxy.applied==1&&group.platformMixConfig==nativeMix&&group.blurRadius==0,
            "repeated group requests initialize once and restore the native config");
        ViewBlurProxy wallpaper=new ViewBlurProxy(group) {
            @Override public Object getBlurType(){return new BlurTypeBlendWallpaper();}
        };
        String blend=B+"ViewBlurProxy#applyConfigToBlendWallpaper";
        frame=before(blend,wallpaper);
        Object wallpaperMix=CloudCheck.after(B+"BlurConfig#getPlatformMixConfig",group,group.platformMixConfig);
        check(wallpaperMix instanceof BlurMixConfig.BlurMixSingle single&&single.mixColor.top==0x416688aa&&
            single.mixColor.bottom==0&&single.getPlaceHolderColor()==0x416688aa,
            "group wallpaper backend gets a compositor mix instead of an unsupported shader");
        after(blend,frame);
        check(group.platformMixConfig==nativeMix,"wallpaper draw restores the group platform mix");
        frame=before(apply,proxy);
        check(group.platformMixConfig instanceof BlurMixConfig.BlurMixMultiWithShader restored&&
            restored.foregroundShaderParam.topLayerColor==0x416688aa,
            "returning to platform blur discards the cached wallpaper mix");
        after(apply,frame);
        GroupController controller=new GroupController();
        AutoBlurDrawable background=new AutoBlurDrawable(proxy);overlay.setBackground(background);
        controller.flushBackground(overlay,row,"attach");
        String flush="com.oplus.systemui.statusbar.notification.stack.OplusNotificationChildrenContainerOverlayExImpl#flushBackground";
        after(flush,CloudCheck.param(controller,null,overlay,row,"attach"));
        check(((GradientDrawable)background.defaultDrawable).getColor().getDefaultColor()==0x416688aa,
            "group fallback matches the notification tint after attachment");
        Object mask=overlay.overlayMaskDrawer;
        frame=before(draw,overlay,new android.graphics.Canvas());
        check(overlay.overlayMaskDrawer==null&&overlay.stackMaskDrawer!=null&&overlay.aodMaskDrawer!=null,
            "custom tint skips only the extra low-Gaussian group color pass");
        frame.failure=new IllegalStateException();after(draw,frame);
        check(overlay.overlayMaskDrawer==mask,"group mask callback restores after a failed draw");
        settings.putInt("notification_card_color",0);CloudCheck.config(settings);NotificationCardHook.refresh();
        check(((GradientDrawable)background.defaultDrawable).getColor().getDefaultColor()==0,
            "cached fallback follows a live change to transparent tint");
        settings.putBoolean("notification_card_tint",false);CloudCheck.config(settings);NotificationCardHook.refresh();
        frame=before(draw,overlay,new android.graphics.Canvas());
        check(overlay.overlayMaskDrawer==mask&&((GradientDrawable)background.defaultDrawable).getColor().getDefaultColor()==0xff123456,
            "blur without custom tint keeps the system mask and fallback");
        after(draw,frame);
        settings.putBoolean("notification_card_tint",true);CloudCheck.config(settings);NotificationCardHook.refresh();
        settings.putBoolean("enabled",false);CloudCheck.config(settings);NotificationCardHook.refresh();
        check(((GradientDrawable)background.defaultDrawable).getColor().getDefaultColor()==0xff123456,
            "module off rebuilds the original group fallback");
        frame=before(draw,overlay,new android.graphics.Canvas());
        check(overlay.overlayMaskDrawer==mask&&overlay.topCornerRadius==47f&&overlay.bottomCornerRadius==47f,
            "module off restores group mask and outline");
        after(draw,frame);
        settings.putInt("notification_card_color",0x416688aa);settings.putBoolean("enabled",true);
        CloudCheck.config(settings);NotificationCardHook.refresh();
    }
    public static void main(String[] args)throws Throwable {
        ShadeHook.install("com.android.systemui","com.android.systemui",NotificationExpansionCheck.class.getClassLoader());
        Bundle b=new Bundle();b.putBoolean("enabled",true);
        b.putBoolean("notification_card_corner_enabled",true);b.putInt("notification_card_corner",13);
        b.putBoolean("notification_card_blur",true);b.putInt("notification_card_radius",73);
        b.putBoolean("notification_card_tint",true);b.putInt("notification_card_color",0x416688aa);
        b.putBoolean("banner_corner_enabled",true);b.putInt("banner_corner",25);
        CloudCheck.config(b);
        Row row=new Row();View background=row.mBackgroundNormal;background.parent=row;
        BlurConfig c=config();ViewBlurProxy proxy=new ViewBlurProxy(c);
        NotificationStyleCheck.Manager manager=new NotificationStyleCheck.Manager();manager.proxy=proxy;
        CloudCheck.after(NotificationStyleCheck.M+"requireBlurProxyForView",manager,proxy,background,NotificationStyleCheck.CardType.NOTIFICATION,1f,null);
        float density=background.getResources().getDisplayMetrics().density;
        for(int corner:new int[]{13,30,0,7}) {
            b.putInt("notification_card_corner",corner);CloudCheck.config(b);
            for(float progress:new float[]{1f,.75f,.5f,0f,.5f,1f}) {
                row.top=progress;row.bottom=1f-progress;
                // setRadius -> NotificationBackgroundViewExtImp.updateRadius writes the row's
                // already-customized pixel radii back into the native BlurConfig edge fields.
                c.leftTopCornerRadius=c.rightTopCornerRadius=((Number)CloudCheck.after(
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow#getTopCornerRadius",row,47*row.top)).floatValue();
                c.leftBottomCornerRadius=c.rightBottomCornerRadius=((Number)CloudCheck.after(
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow#getBottomCornerRadius",row,47*row.bottom)).floatValue();
                HookCallback.Param outer=before(B+"ViewBlurProxy#applyBlurConfig",proxy);
                HookCallback.Param inner=before(B+"ViewBlurProxy#applyConfigToPlatformBlur",proxy);
                check(Math.abs(c.leftTopCornerRadius-corner*density*row.top)<.001f &&
                    Math.abs(c.rightBottomCornerRadius-corner*density*row.bottom)<.001f,
                    "row radius is applied once at corner="+corner+", roundness="+progress);
                after(B+"ViewBlurProxy#applyConfigToPlatformBlur",inner);
                after(B+"ViewBlurProxy#applyBlurConfig",outer);
                check(c.cornerRadius==47 && c.leftTopCornerRadius==corner*density*row.top,
                    "nested consumers restore native radius and latest animation edges");
            }
        }
        b.putInt("notification_card_corner",13);CloudCheck.config(b);row.top=1;row.bottom=.5f;
        checkGroupOverlay(b,row,manager);
        Row otherRow=new Row();otherRow.top=.25f;otherRow.bottom=0f;
        View otherBackground=otherRow.mBackgroundNormal;otherBackground.parent=otherRow;
        BlurConfig other=config();ViewBlurProxy otherProxy=new ViewBlurProxy(other);
        CloudCheck.after(NotificationStyleCheck.M+"requireBlurProxyForView",manager,otherProxy,otherBackground,NotificationStyleCheck.CardType.NOTIFICATION,1f,null);
        HookCallback.Param first=before(B+"ViewBlurProxy#applyConfigToPlatformBlur",proxy);
        HookCallback.Param second=before(B+"ViewBlurProxy#applyConfigToPlatformBlur",otherProxy);
        check(c.leftTopCornerRadius==13*density && c.leftBottomCornerRadius==6.5f*density &&
            other.leftTopCornerRadius==3.25f*density && other.leftBottomCornerRadius==0,
            "interleaved notifications keep their own animation roundness");
        after(B+"ViewBlurProxy#applyConfigToPlatformBlur",second);after(B+"ViewBlurProxy#applyConfigToPlatformBlur",first);
        before(NotificationStyleCheck.M+"blurForHeadsUp",manager,background,true);
        first=before(B+"ViewBlurProxy#applyConfigToMotionBlur",proxy);
        check(c.leftTopCornerRadius==25*density && c.leftBottomCornerRadius==12.5f*density,
            "heads-up switches radius without rescaling the row animation fraction");
        after(B+"ViewBlurProxy#applyConfigToMotionBlur",first);
        before(NotificationStyleCheck.M+"cancelBlurForHeadsUp",manager,background,true);
        StackHelper stack=new StackHelper();stack.view=background;
        stack.configMap.put(1,config());stack.configMap.put(2,config());
        HookCallback.Param created=CloudCheck.param(stack,null,background,null,null);after(STACK,created);
        for(BlurConfig layer:stack.configMap.values()) {
            Object nativeMix=layer.platformMixConfig;
            HookCallback.Param draw=before(DRAW,new Object(),layer,1f);
            check(layer.cornerRadius==13*density && layer.leftBottomCornerRadius==6.5f*density && layer.blurRadius==73,
                "stack layer receives the same corner, row roundness and blur as its main notification");
            check(((BlurMixConfig.BlurMixMultiWithShader)layer.platformMixConfig).foregroundShaderParam.topLayerColor==0x416688aa,
                "stack layer receives the notification tint during a direct drawable update");
            draw.failure=new IllegalStateException("renderer failure");after(DRAW,draw);
            check(layer.cornerRadius==47 && layer.blurRadius==0 && layer.platformMixConfig==nativeMix,
                "stack native material restores even after a failed draw");
        }
        int applied=stack.applied,refreshed=row.refreshed;NotificationCardHook.refresh();
        check(stack.applied>applied,"live settings also rebuild cached stack backgrounds");
        check(row.refreshed>refreshed,"live settings refresh notification clipping with stack material");
        b.putInt("notification_card_color",0);b.putInt("notification_card_corner",0);b.putInt("notification_card_radius",151);CloudCheck.config(b);
        for(BlurConfig layer:stack.configMap.values()) {
            HookCallback.Param draw=before(DRAW,new Object(),layer,1f);
            var mix=(BlurMixConfig.BlurMixMultiWithShader)layer.platformMixConfig;
            check(layer.cornerRadius==0 && layer.leftTopCornerRadius==0 && layer.blurRadius==151 &&
                mix.foregroundShaderParam.topMode==0 && mix.backgroundShaderParam.topMode==0,
                "existing stack layers follow zero tint, square corners and a new blur radius");after(DRAW,draw);
        }
        BlurConfig unrelated=config();Object unrelatedMix=unrelated.platformMixConfig;
        HookCallback.Param untracked=before(DRAW,new Object(),unrelated,1f);
        check(unrelated.cornerRadius==47 && unrelated.blurRadius==0 && unrelated.platformMixConfig==unrelatedMix,
            "direct drawable hook preserves unrelated system materials");after(DRAW,untracked);
        // C17's direct radius receiver can run with inlined/unhooked row getters.
        // Replay that path with native incoming values, without calling the getter hooks.
        String receiver="com.android.systemui.statusbar.notification.row.NotificationBackgroundView#setRadius";
        var direct=new com.android.systemui.statusbar.notification.row.NotificationBackgroundView();
        Row directRow=new Row();direct.parent=directRow;directRow.mBackgroundNormal=direct;
        b.putInt("notification_card_corner",13);
        b.putBoolean("notification_card_blur",false);b.putBoolean("notification_card_tint",false);
        CloudCheck.config(b);
        for(boolean headsUp:new boolean[]{false,true}) {
            NotificationCardHook.track(direct,headsUp?"banner":"notification-card");
            for(int radius:new int[]{0,13,64})for(float fraction:new float[]{0,.5f,1}) {
                b.putInt(headsUp?"banner_corner":"notification_card_corner",radius);CloudCheck.config(b);
                directRow.top=fraction;directRow.bottom=1-fraction;
                HookCallback.Param received=before(receiver,direct,47*fraction,47*(1-fraction),true);
                direct.setRadius((Float)received.args[0],(Float)received.args[1],(Boolean)received.args[2]);after(receiver,received);
                float top=radius*density*fraction,bottom=radius*density*(1-fraction);
                check(direct.top==top && direct.bottom==bottom && direct.strokeRadius==top && direct.shadowRadius==top &&
                    direct.focusRadius==Math.max(0,top-1),
                    "direct "+(headsUp?"heads-up":"notification")+" edges use radius="+radius+" fraction="+fraction+" without getter hooks");
            }
        }
        // A background nested in a host container still consumes the row's animation fractions.
        View wrapper=new View();wrapper.parent=directRow;direct.parent=wrapper;
        NotificationCardHook.track(direct,"notification-card");
        b.putInt("notification_card_corner",64);CloudCheck.config(b);
        directRow.top=.5f;directRow.bottom=.25f;
        BlurConfig nested=config();NotificationCardHook.trackBlur(direct,nested);
        Reflect.setAdditionalInstanceField(nested,"thunder.role","notification-card");
        nested.leftTopCornerRadius=nested.rightTopCornerRadius=64*density*.5f;
        nested.leftBottomCornerRadius=nested.rightBottomCornerRadius=64*density*.25f;
        HookCallback.Param nestedDraw=before(B+"ViewBlurProxy#applyConfigToPlatformBlur",new ViewBlurProxy(nested));
        check(nested.leftTopCornerRadius==64*density*.5f&&nested.leftBottomCornerRadius==64*density*.25f,
            "nested notification background reads row fractions instead of scaling already customized pixels");
        after(B+"ViewBlurProxy#applyConfigToPlatformBlur",nestedDraw);
        int directRefreshes=directRow.refreshed;NotificationCardHook.refresh();
        check(directRow.refreshed>directRefreshes,"direct radius receiver registers ordinary rows for live refresh");
        NotificationCardHook.track(direct,"banner");
        b.putBoolean("banner_corner_enabled",false);CloudCheck.config(b);
        HookCallback.Param nativeRadius=before(receiver,direct,47f,31f,false);
        check(nativeRadius.args[0].equals(47f)&&nativeRadius.args[1].equals(31f)&&nativeRadius.args[2].equals(false),
            "disabled heads-up radius retains native values and smooth flag");after(receiver,nativeRadius);
        NotificationCardHook.track(direct,"notification-card");
        b.putBoolean("notification_card_corner_enabled",false);CloudCheck.config(b);
        nativeRadius=before(receiver,direct,47f,31f,true);
        check(nativeRadius.args[0].equals(47f)&&nativeRadius.args[1].equals(31f),"disabled notification corners restore native radius");after(receiver,nativeRadius);
        b.putBoolean("notification_card_corner_enabled",true);b.putBoolean("enabled",false);CloudCheck.config(b);
        nativeRadius=before(receiver,direct,47f,31f,true);
        check(nativeRadius.args[0].equals(47f)&&nativeRadius.args[1].equals(31f),"module off restores direct edge geometry");after(receiver,nativeRadius);
        b.putBoolean("enabled",false);CloudCheck.config(b);
        for(BlurConfig layer:stack.configMap.values()) {
            HookCallback.Param draw=before(DRAW,new Object(),layer,1f);
            check(layer.cornerRadius==47 && layer.blurRadius==0,"module off restores native stack material");after(DRAW,draw);
        }
        if(!failures.isEmpty())throw new AssertionError(failures.size()+" expansion regressions: "+failures);
        System.out.println("Verified "+count+" notification expansion checks; device rendering remains unverified.");
    }
}
