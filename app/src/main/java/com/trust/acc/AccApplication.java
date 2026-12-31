package com.trust.acc;

import android.app.Application;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Application entry point ensuring saved liturgical theme preferences apply on every
 * cold start (including deep-link .acc/.json opens) and providing a shared I/O executor.
 */
public class AccApplication extends Application {

    private static final AtomicInteger IO_THREAD_COUNTER = new AtomicInteger(1);
    private static final ExecutorService IO_EXECUTOR = Executors.newFixedThreadPool(
            Math.max(3, Math.min(4, Runtime.getRuntime().availableProcessors())),
            runnable -> {
                Thread t = new Thread(runnable, "acc-io-" + IO_THREAD_COUNTER.getAndIncrement());
                t.setDaemon(true);
                t.setPriority(Thread.NORM_PRIORITY - 1);
                return t;
            }
    );

    @Override
    public void onCreate() {
        super.onCreate();
        applySavedTheme();
    }

    public static ExecutorService ioExecutor() {
        return IO_EXECUTOR;
    }

    private void applySavedTheme() {
        SharedPreferences themePrefs = getSharedPreferences("theme_prefs", MODE_PRIVATE);
        String userTheme = themePrefs.getString("mode", "system");
        if ("dark".equals(userTheme)) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        } else if ("light".equals(userTheme)) {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        } else {
            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
        }
    }
}
