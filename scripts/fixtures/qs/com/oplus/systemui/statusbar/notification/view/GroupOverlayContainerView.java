package com.oplus.systemui.statusbar.notification.view;

public final class GroupOverlayContainerView extends android.view.View {
    public float topCornerRadius=47f,bottomCornerRadius=47f;
    public Object overlayMaskDrawer=new Object(),stackMaskDrawer=new Object(),aodMaskDrawer=new Object();
    public float getTopCornerRadius(){return topCornerRadius;}
    public float getBottomCornerRadius(){return bottomCornerRadius;}
    public void setTopCornerRadius(float radius){topCornerRadius=radius;}
    public void setBottomCornerRadius(float radius){bottomCornerRadius=radius;}
}
