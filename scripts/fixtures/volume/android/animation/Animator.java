package android.animation;

import java.util.ArrayList;

public class Animator {
    private long delay;
    public long getStartDelay(){return delay;}
    public void setStartDelay(long delay){this.delay=delay;}
    public long getTotalDuration(){return delay;}
    public interface AnimatorListener {
        default void onAnimationStart(Animator a){}
        default void onAnimationEnd(Animator a){}
        default void onAnimationCancel(Animator a){}
        default void onAnimationRepeat(Animator a){}
    }
    private final ArrayList<AnimatorListener> callbacks=new ArrayList<>();
    public void addListener(AnimatorListener l){callbacks.add(l);}
    public void removeListener(AnimatorListener l){callbacks.remove(l);}
    public void removeAllListeners(){callbacks.clear();}
    public ArrayList<AnimatorListener> getListeners(){return new ArrayList<>(callbacks);}
    protected void dispatchStart(){for(var l:getListeners())l.onAnimationStart(this);}
    protected void dispatchEnd(){for(var l:getListeners())l.onAnimationEnd(this);}
    protected void dispatchCancel(){for(var l:getListeners())l.onAnimationCancel(this);}
    public void start(){dispatchStart();}
    public void end(){dispatchEnd();}
    public void cancel(){dispatchCancel();dispatchEnd();}
}
