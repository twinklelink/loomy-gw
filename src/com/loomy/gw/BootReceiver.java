package com.loomy.gw;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** 开机自启：把网关拉回前台服务，做到「一直活着」。 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent intent) {
        if (!Prefs.autoStart(c)) return;
        Intent i = new Intent(c, GatewayService.class).setAction(GatewayService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) c.startForegroundService(i);
        else c.startService(i);
    }
}
