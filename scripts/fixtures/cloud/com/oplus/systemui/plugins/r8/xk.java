package com.oplus.systemui.plugins.r8;

public final class xk {
    public static final xk f=new xk();
    public final Controller c=new Controller();
    public static final class Controller {
        public final Container container=new Container();
        public Container l(){return container;}
    }
    public static final class Container extends android.view.View {
        public enum State { NORMAL,MIN }
        public String m="current";
        public boolean unbound;
        public State n=State.NORMAL;
        public final android.view.View mini=new android.view.View();
        public final android.view.View capsule=new android.view.View();
        public android.view.View getMiniView(){return mini;}
        public android.view.View f(String key){return !unbound&&m.equals(key)?capsule:null;}
    }
}
