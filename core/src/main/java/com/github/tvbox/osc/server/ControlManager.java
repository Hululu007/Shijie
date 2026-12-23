package com.github.tvbox.osc.server;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import com.github.tvbox.osc.event.Actions;
import com.github.tvbox.osc.event.RefreshEvent;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.orhanobut.hawk.Hawk;

import org.greenrobot.eventbus.EventBus;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tv.danmaku.ijk.media.player.IjkMediaPlayer;

/**
 * @author pj567
 * @date :2021/1/4
 * @description:
 */
public class ControlManager {
    private static ControlManager instance;
    private RemoteServer mServer = null;
    public static Context mContext;

    private ControlManager() {

    }

    public static ControlManager get() {
        if (instance == null) {
            synchronized (ControlManager.class) {
                if (instance == null) {
                    instance = new ControlManager();
                }
            }
        }
        return instance;
    }

    public static void init(Context context) {
        mContext = context;
    }

    public String getAddress(boolean local) {
        if (mServer == null || !mServer.isStarting()) {
            startServer();
        }
        if (mServer == null || !mServer.isStarting()) {
            return "";
        }
        return local ? mServer.getLoadAddress() : mServer.getServerAddress();
    }

    public void startServer() {
        if (mServer != null && mServer.isStarting()) {
            return;
        }
        // 局域网遥控默认关：只绑回环地址，局域网内的设备连 9978/9979 都握不上手
        boolean lan = Boolean.TRUE.equals(Hawk.get(HawkConfig.LAN_REMOTE_ENABLED, false));
        RemoteServer.setLanEnabled(lan);
        String bindHost = lan ? "0.0.0.0" : "127.0.0.1";
        do {
            mServer = new RemoteServer(bindHost, RemoteServer.serverPort, mContext);
            mServer.setDataReceiver(new DataReceiver() {
                @Override
                public void onTextReceived(String text) {
                    if (!TextUtils.isEmpty(text)) {
                        Intent intent = new Intent(Actions.SEARCH);
                        intent.setPackage(mContext.getPackageName());
                        intent.putExtra("title", text);
                        mContext.sendBroadcast(intent);
                    }
                }

                @Override
                public void onApiReceived(String url) {
                    EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_API_URL_CHANGE, url));
                }

                @Override
                public void onLiveApiReceived(String url) {
                    if (!TextUtils.isEmpty(url)) {
                        Hawk.put(HawkConfig.LIVE_API_URL, url);
                        HistoryHelper.setLiveApiHistory(url);
                    }
                    EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_LIVE_API_URL_CHANGE, url));
                }

                @Override
                public void onDanmuApiReceived(String url) {
                    Hawk.put(HawkConfig.DANMU_API, TextUtils.isEmpty(url) ? "" : url);
                    EventBus.getDefault().post(new RefreshEvent(RefreshEvent.TYPE_SET_DANMU_SETTINGS, false));
                }

                @Override
                public void onPushReceived(String url) {
                    if (TextUtils.isEmpty(url)) return;
                    Intent intent = new Intent(Actions.PUSH);
                    intent.setPackage(mContext.getPackageName());
                    intent.putExtra("url", url);
                    mContext.sendBroadcast(intent);
                }
            });
            try {
                mServer.start();
                com.github.catvod.Proxy.set(RemoteServer.serverPort);
                IjkMediaPlayer.setDotPort(Hawk.get(HawkConfig.DOH_URL, 0) > 0, RemoteServer.serverPort);
                break;
            } catch (IOException ex) {
                RemoteServer.serverPort++;
                mServer.stop();
            }
        } while (RemoteServer.serverPort < 9999);
    }

    public void stopServer() {
        if (mServer != null && mServer.isStarting()) {
            mServer.stop();
        }
        mServer = null;
    }

    /** 切换局域网遥控后重启服务：端口回到 9978 重新挑，绑定地址跟着开关走 */
    public void restart() {
        stopServer();
        RemoteServer.serverPort = 9978;
        startServer();
    }

    public boolean isLanEnabled() {
        return RemoteServer.isLanEnabled();
    }

    public String getPairingCode() {
        return RemoteServer.getPairingCode();
    }

    public void refreshPairingCode() {
        RemoteServer.refreshPairingCode();
    }

    /** 局域网里可用的地址；开关关着时返回空串（服务没绑网卡，给了也连不上） */
    public String getLanAddress() {
        if (mServer == null || !mServer.isStarting() || !RemoteServer.isLanEnabled()) return "";
        return mServer.getServerAddress();
    }

    public String getLocalAddress() {
        if (mServer == null || !mServer.isStarting()) {
            startServer();
        }
        return mServer == null ? "" : mServer.getLoadAddress();
    }
}
