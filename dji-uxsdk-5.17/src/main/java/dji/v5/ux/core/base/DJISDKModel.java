/*
 * Copyright (c) 2018-2020 DJI
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *
 */

package dji.v5.ux.core.base;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import dji.sdk.keyvalue.key.DJIKey;
import dji.v5.common.utils.RxUtil;
import io.reactivex.rxjava3.core.Completable;
import io.reactivex.rxjava3.core.Flowable;
import io.reactivex.rxjava3.core.Single;

/**
 * Encapsulates communication with SDK KeyManager for SDKKeys.
 */
public class DJISDKModel {

    // FlyMacro change: everything below goes through "source", so demo mode can answer for the drone.
    private static final DroneSource REAL_DRONE = new RealDroneSource();
    private static volatile DroneSource source = REAL_DRONE;

    /**
     * Chooses who answers for the drone. Set it before creating any widgets.
     *
     * @param newSource the demo drone, or null for the real one.
     */
    public static void setSource(@Nullable DroneSource newSource) {
        source = newSource == null ? REAL_DRONE : newSource;
    }

    public static boolean isRealDrone() {
        return source == REAL_DRONE;
    }

    private DJISDKModel() {
    }

    public static DJISDKModel getInstance() {
        return DJISDKModel.SingletonHolder.instance;
    }

    /**
     * Stops observing changes of all keys registered for the given listener.
     *
     * @param listener The listener to unregister.
     */
    public void removeListener(@NonNull final Object listener) {
        RxUtil.removeListener(listener);
    }

    /**
     * Subscribes the listener object to all changes of value on the given  key.
     *
     * @param key      A valid value-based key (get, set and/or action)
     * @param listener Listener that is subscribing.
     * @return A flowable that emits objects based on a key.
     */
    @NonNull
    public <T> Flowable<T> addListener(@NonNull final DJIKey<T> key, @NonNull final Object listener) {
        return source.addListener(key, listener);
    }

    /**
     * Performs a get on a gettable key, pulling the information from the product if
     * necessary.
     *
     * @param key A valid gettable key.
     * @return A single that emits one object based on a key.
     */
    @NonNull
    public <T> Single<T> getValue(@NonNull final DJIKey<T> key) {
        return source.getValue(key);
    }

    /**
     * Returns the latest known value if available for the key. Does not pull it from
     * the product if unavailable.
     *
     * @param key An instance of DJIKey.
     * @return The value associated with the key.
     */
    @Nullable
    public <T> T getCacheValue(@NonNull final DJIKey<T> key) {
        return source.getCacheValue(key);
    }

    /**
     * Performs a set on a settable key, changing attributes on the connected product.
     *
     * @param key   A valid settable key.
     * @param value A value object relevant to the given key.
     * @return A completable indicating success/error setting the value.
     */
    @NonNull
    public <T> Completable setValue(@NonNull final DJIKey<T> key, @NonNull final T value) {
        return source.setValue(key, value);
    }

    /**
     * Performs an action on an actionable key.
     *
     * @param key      A valid actionable key.
     * @param argument Optional arguments relevant to the specific key.
     * @return A completable indicating success/error performing the action.
     */
    @NonNull
    public <Param, Result> Completable performActionWithOutResult(@NonNull final DJIKey.ActionKey<Param, Result> key,
                                                                  final Param argument) {
        return source.performAction(key, argument);
    }

    @NonNull
    public <Param, Result> Completable performActionWithOutResult(@NonNull final DJIKey.ActionKey<Param, Result> key) {
        return performActionWithOutResult(key, null);
    }

    /**
     * Determines if a key is supported by the connected product.
     *
     * @param key Key to be check on current product.
     * @return `true` if the key is supported.
     */
    public <T> boolean isKeySupported(DJIKey<T> key) {
        return source.isKeySupported(key);
    }


    private static class SingletonHolder {
        private static final DJISDKModel instance = new DJISDKModel();
    }
}