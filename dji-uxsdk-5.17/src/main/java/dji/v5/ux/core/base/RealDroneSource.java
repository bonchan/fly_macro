package dji.v5.ux.core.base;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import dji.sdk.keyvalue.key.DJIKey;
import dji.v5.common.utils.RxUtil;
import dji.v5.manager.KeyManager;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Single;

/** FlyMacro addition: the calls that were in {@link DJISDKModel} before, unchanged. */
public class RealDroneSource implements DroneSource {
    @NonNull
    @Override
    public <T> Flowable<T> addListener(@NonNull DJIKey<T> key, @NonNull Object listener) {
        return RxUtil.addListener(key, listener);
    }

    @NonNull
    @Override
    public <T> Single<T> getValue(@NonNull DJIKey<T> key) {
        return RxUtil.getValue(key);
    }

    @Nullable
    @Override
    public <T> T getCacheValue(@NonNull DJIKey<T> key) {
        return KeyManager.getInstance().getValue(key);
    }

    @NonNull
    @Override
    public <T> Completable setValue(@NonNull DJIKey<T> key, @NonNull T value) {
        return RxUtil.setValue(key, value);
    }

    @NonNull
    @Override
    public <P, R> Completable performAction(@NonNull DJIKey.ActionKey<P, R> key, @Nullable P argument) {
        return RxUtil.performActionWithOutResult(key, argument);
    }

    @Override
    public <T> boolean isKeySupported(@NonNull DJIKey<T> key) {
        return KeyManager.getInstance().isKeySupported(key);
    }
}
