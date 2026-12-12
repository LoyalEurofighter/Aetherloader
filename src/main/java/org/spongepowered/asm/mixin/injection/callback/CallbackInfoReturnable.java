package org.spongepowered.asm.mixin.injection.callback;

public class CallbackInfoReturnable<R> extends CallbackInfo {

    private R returnValue;
    private boolean returnValueSet;

    public CallbackInfoReturnable(String id, boolean cancellable) {
        super(id, cancellable);
    }

    public CallbackInfoReturnable(String id, boolean cancellable, R initialValue) {
        super(id, cancellable);
        this.returnValue = initialValue;
    }

    public void setReturnValue(R returnValue) {
        cancel();
        this.returnValue = returnValue;
        this.returnValueSet = true;
    }

    public R getReturnValue() {
        return returnValue;
    }

    public boolean isReturnValueSet() {
        return returnValueSet;
    }

    public int getReturnValueI() {
        return returnValue instanceof Number n ? n.intValue() : 0;
    }

    public boolean getReturnValueZ() {
        return Boolean.TRUE.equals(returnValue);
    }

    public double getReturnValueD() {
        return returnValue instanceof Number n ? n.doubleValue() : 0.0;
    }
}
