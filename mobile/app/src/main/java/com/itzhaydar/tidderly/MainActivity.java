package com.itzhaydar.tidderly;

import android.content.Intent;
import android.net.Uri;
import com.google.androidbrowserhelper.trusted.LauncherActivity;

public final class MainActivity extends LauncherActivity {
    @Override
    protected Uri getUrlForIntent(Intent intent) {
        if (!Intent.ACTION_VIEW.equals(intent.getAction())) return null;
        Uri url = intent.getData();
        if (url == null
                || !"https".equals(url.getScheme())
                || !"tidderly-web.vercel.app".equals(url.getHost())
                || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)) {
            return null;
        }
        return url;
    }
}
