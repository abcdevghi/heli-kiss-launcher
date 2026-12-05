package fr.neamar.kiss.forwarder;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.ContextMenu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.result.Result;

public class ForwarderManager extends Forwarder {
    private final Widgets widgetsForwarder;
    private final LiveWallpaper liveWallpaperForwarder;
    private final InterfaceTweaks interfaceTweaks;
    private final ExperienceTweaks experienceTweaks;
    private final Favorites favoritesForwarder;
    private final OreoShortcuts shortcutsForwarder;
    private final TagsMenu tagsMenu;
    private final Notification notificationForwarder;
    private final MotionTweaks motionTweaks;

    public ForwarderManager(MainActivity mainActivity) {
        super(mainActivity);

        this.widgetsForwarder = new Widgets(mainActivity);
        this.interfaceTweaks = new InterfaceTweaks(mainActivity);
        this.liveWallpaperForwarder = new LiveWallpaper(mainActivity);
        this.experienceTweaks = new ExperienceTweaks(mainActivity);
        this.favoritesForwarder = new Favorites(mainActivity);
        this.shortcutsForwarder = new OreoShortcuts(mainActivity);
        this.notificationForwarder = new Notification(mainActivity);
        this.tagsMenu = new TagsMenu(mainActivity);
        this.motionTweaks = new MotionTweaks(mainActivity);
    }

    public void onCreate() {
        favoritesForwarder.onCreate();
        widgetsForwarder.onCreate();
        // empty areas of the widget scroll area behave as a non-widget area
        widgetsForwarder.setEmptyAreaTouchListener(new View.OnTouchListener() {
            // click semantics are owned by the gesture pipeline the events are forwarded to
            @SuppressLint("ClickableViewAccessibility")
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                experienceTweaks.onTouch(event);
                liveWallpaperForwarder.onTouch(v, event);
                return true;
            }
        });
        interfaceTweaks.onCreate();
        experienceTweaks.onCreate();
        shortcutsForwarder.onCreate();
        tagsMenu.onCreate();
        motionTweaks.onCreate();
    }

    public void onStart() {
    }

    public void onResume() {
        interfaceTweaks.onResume();
        experienceTweaks.onResume();
        notificationForwarder.onResume();
        tagsMenu.onResume();
        motionTweaks.onResume();
    }

    public void onPause() {
        motionTweaks.onPause();
        experienceTweaks.onPause();
        notificationForwarder.onPause();
    }

    public void onStop() {
    }

    public void onDestroy() {
        motionTweaks.onDestroy();
        widgetsForwarder.onDestroy();
    }

    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        widgetsForwarder.onActivityResult(requestCode, resultCode, data);
    }

    public boolean onOptionsItemSelected(MenuItem item) {
        return widgetsForwarder.onOptionsItemSelected(item);
    }

    public void onCreateContextMenu(ContextMenu menu) {
        widgetsForwarder.onCreateContextMenu(menu);
    }

    public boolean onTouch(View view, MotionEvent event) {
        experienceTweaks.onTouch(event);
        return liveWallpaperForwarder.onTouch(view, event);
    }

    public void onDataSetChanged() {
        widgetsForwarder.onDataSetChanged();
    }

    public void updateSearchRecords(String query) {
        experienceTweaks.updateSearchRecords(query);
    }

    public void onFavoriteChange() {
        favoritesForwarder.onFavoriteChange();
        experienceTweaks.onFavoriteChange();
    }

    public void onDisplayKissBar(boolean display) {
        experienceTweaks.onDisplayKissBar(display);
        motionTweaks.onDisplayKissBar(display);
    }

    public void onItemClick(int position, View v) {
        motionTweaks.onItemClick(position, v);
    }

    public boolean onItemLongClick(int position, View v) {
        return motionTweaks.onItemLongClick(position, v);
    }

    public void onFavoriteClick(@NonNull View v, @NonNull Result<?> result) {
        motionTweaks.onFavoriteClick(v, result);
    }

    public boolean handleBackPressed() {
        return motionTweaks.handleBackPressed();
    }

    public boolean tryAnimatedExit(@NonNull Runnable onFinish) {
        return motionTweaks.tryAnimatedExit(onFinish);
    }

    public boolean dispatchTouchEvent(@NonNull MotionEvent ev) {
        return motionTweaks.dispatchTouchEvent(ev);
    }

    public boolean onMenuButtonClicked(View menuButton) {
        return tagsMenu.onMenuButtonClicked(menuButton);
    }

    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        interfaceTweaks.onConfigurationChanged(newConfig);
        favoritesForwarder.onConfigurationChanged(newConfig);
        widgetsForwarder.onConfigurationChanged(newConfig);
    }
}
