package dev.loukios.linktowindows.launcher;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public final class LauncherActivity extends Activity {
    private static final String LINK_TO_WINDOWS_PACKAGE =
            "com.microsoft.appmanager";
    private static final String LINK_TO_WINDOWS_ACTIVITY =
            "com.microsoft.appmanager.StartUpActivity";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Intent intent = new Intent()
                .setClassName(
                        LINK_TO_WINDOWS_PACKAGE,
                        LINK_TO_WINDOWS_ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
    }
}
