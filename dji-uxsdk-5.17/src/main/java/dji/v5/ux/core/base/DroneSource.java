package dji.v5.ux.core.base;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import dji.sdk.keyvalue.key.DJIKey;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Single;

/** FlyMacro addition: where the widgets get their data and send their commands. See {@link DJISDKModel}. */
public interface DroneSource {
    @NonNull
    <T> Flowable<T> addListener(@NonNull DJIKey<T> key, @NonNull Object listener);

    @NonNull
    <T> Single<T> getValue(@NonNull DJIKey<T> key);

    @Nullable
    <T> T getCacheValue(@NonNull DJIKey<T> key);

    @NonNull
    <T> Completable setValue(@NonNull DJIKey<T> key, @NonNull T value);

    @NonNull
    <P, R> Completable performAction(@NonNull DJIKey.ActionKey<P, R> key, @Nullable P argument);

    <T> boolean isKeySupported(@NonNull DJIKey<T> key);
}
