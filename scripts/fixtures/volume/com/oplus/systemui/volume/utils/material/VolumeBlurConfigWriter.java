package com.oplus.systemui.volume.utils.material;
public class VolumeBlurConfigWriter {
    public int barWrites;
    public void writePanelPlatform(Object config,android.content.Context context,Object corner,boolean motion){}
    public void writeSideAccessoryPlatform(Object config,android.content.Context context,Object corner,float phase,android.view.View view){}
    public void writeBarPlatform(Object config,android.content.Context context,Object corner,float phase,android.view.View view){barWrites++;}
}
