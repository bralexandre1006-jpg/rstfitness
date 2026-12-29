/*  Copyright (C) 2023-2024 José Rebelo

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.services;

import android.os.Handler;
import android.os.Looper;

import com.google.protobuf.ByteString;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.alexandre.rstfitness.AppliMontre;
import com.alexandre.rstfitness.AppsMontre;
import com.alexandre.rstfitness.MessagesFocus;

import nodomain.freeyourgadget.gadgetbridge.R;
import nodomain.freeyourgadget.gadgetbridge.deviceevents.GBDeviceEventAppInfo;
import nodomain.freeyourgadget.gadgetbridge.devices.xiaomi.XiaomiFWHelper;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDevice;
import nodomain.freeyourgadget.gadgetbridge.impl.GBDeviceApp;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.Rpk;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkInfo;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkInfoList;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkLaunch;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkList;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkMessage;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.RpkSessionEnd;
import nodomain.freeyourgadget.gadgetbridge.proto.xiaomi.XiaomiProto;
import nodomain.freeyourgadget.gadgetbridge.service.devices.xiaomi.XiaomiSupport;
import nodomain.freeyourgadget.gadgetbridge.util.GB;

public class XiaomiRpkService extends AbstractXiaomiService implements XiaomiDataUploadService.Callback {
    private static final Logger LOG = LoggerFactory.getLogger(XiaomiRpkService.class);

    public static final int COMMAND_TYPE = 20;

    public static final int CMD_RPK_LIST = 0;
    public static final int CMD_RPK_SET = 1;
    public static final int CMD_RPK_DELETE = 3;
    public static final int CMD_RPK_INSTALL = 1;
    public static final int CMD_RPK_INSTALLED = 2;
    public static final int CMD_RPK_LAUNCH = 4;
    // Actually REQUEST_PHONE_APP_STATUS: the watch app asks whether its phone app is there
    public static final int CMD_RPK_LAUNCHED = 6;
    // Actually SYNC_PHONE_APP_STATUS, with unknown2 = 1 for connected; the watch opens its interconnect on it
    public static final int CMD_RPK_SESSION_END = 7;
    public static final int CMD_RPK_MESSAGE = 8;
    public static final int CMD_RPK_MESSAGE_FROM_WATCH = 9;

    // Messages waiting for CMD_RPK_LAUNCHED, by rpk id, oldest first
    private final Map<String, Queue<byte[]>> pendingMessages = new ConcurrentHashMap<>();
    // Rpk ids to launch once the rpk list arrives
    private final Set<String> awaitingList = new HashSet<>();
    // The band may not report CMD_RPK_LAUNCHED for an app that is already open
    static final long LAUNCH_TIMEOUT_MILLIS = 5000L;
    private Handler launchTimeout;


    // Not null if we're installing a firmware
    private XiaomiFWHelper fwHelper = null;

    public XiaomiRpkService(final XiaomiSupport support) {
        super(support);
    }

    private final List<GBDeviceApp> apps = new ArrayList<>();
    private final Map<String, ByteString> shaMap = new HashMap<>();

    @Override
    public void handleCommand(final XiaomiProto.Command cmd) {
        switch (cmd.getSubtype()) {
            case CMD_RPK_LAUNCHED:
                onWearAppLaunched(cmd.getRpk().getRpkDel());
                return;
            case CMD_RPK_MESSAGE:
            case CMD_RPK_MESSAGE_FROM_WATCH:
                if (cmd.getRpk().hasRpkMessage()) {
                    final RpkMessage message = cmd.getRpk().getRpkMessage();
                    MessagesFocus.deMontre(message.getApp().getId(), message.getPayload().toByteArray());
                    return;
                }
                break;
            case CMD_RPK_LIST:
                handleRpkList(cmd.getRpk().getRpkList());
                return;
            case CMD_RPK_INSTALLED:
                LOG.debug("Got rpk install complete notification");
                AppsMontre.installee();
                requestRpkList();
                return;
            case CMD_RPK_DELETE:
                // Band may send a delete response in some cases
                LOG.debug("Got rpk delete response");
                requestRpkList();
                return;
            case CMD_RPK_INSTALL:
                final int installStatus = cmd.getRpk().getRpkInstallStart().getCmd();
                LOG.debug("Got rpk install response, status={}", installStatus);
                if (installStatus != 0) {
                    LOG.warn("Rpk install rejected with status {} for {}", installStatus, fwHelper != null ? fwHelper.getId() : "null");
                    AppsMontre.refusee();
                    return;
                }
                LOG.debug("Rpk install accepted, starting upload");
                setDeviceBusy();
                getSupport().getDataUploadService().setCallback(this);
                getSupport().getDataUploadService().requestUpload(XiaomiDataUploadService.TYPE_RPK, fwHelper.getBytes());
                return;
        }

        MessagesFocus.inconnue(cmd.getSubtype());
        LOG.warn("Unknown rpk command {}: {}", cmd.getSubtype(), GB.hexdump(cmd.toByteArray()));
    }

    /**
     * Send a message to an app installed on the band, as observed between the official app and the band:
     * launch the app (CMD_RPK_LAUNCH), wait for CMD_RPK_LAUNCHED, send CMD_RPK_MESSAGE, end with CMD_RPK_SESSION_END.
     * Messages sent before the app reports it launched are queued and all sent in that session, in order.
     *
     * @param appId rpk id as reported in the rpk list
     */
    public void sendWearAppMessage(final String appId, final byte[] payload) {
        pendingMessages.computeIfAbsent(appId, k -> new ArrayDeque<>()).add(payload);
        if (!shaMap.containsKey(appId)) {
            // sha is only known from the rpk list, which is fetched on demand
            LOG.debug("Rpk {} not in the cached list, requesting it", appId);
            awaitingList.add(appId);
            requestRpkList();
            return;
        }
        launchWearApp(appId);
    }

    private void launchWearApp(final String appId) {
        if (MessagesFocus.concerne(appId) && MessagesFocus.ouverte()) {
            sendPendingWithStatus(rpkRef(appId, shaMap.get(appId)), "app déjà ouverte");
            return;
        }
        LOG.debug("Launching {}", appId);
        // The official app sends the package of the app on the band as launch target; the band also accepts the rpk id
        getSupport().sendCommand("launch wear app " + appId, buildLaunchCommand(rpkRef(appId, shaMap.get(appId)), appId));
        if (MessagesFocus.concerne(appId)) {
            if (launchTimeout == null) launchTimeout = new Handler(Looper.getMainLooper());
            launchTimeout.removeCallbacksAndMessages(null);
            launchTimeout.postDelayed(() -> {
                if (!pendingMessages.containsKey(appId)) return;
                MessagesFocus.lancee();
                sendPendingWithStatus(rpkRef(appId, shaMap.get(appId)), "ouverture non confirmée");
            }, LAUNCH_TIMEOUT_MILLIS);
        }
    }

    private void launchAwaitingApps() {
        for (final String appId : awaitingList) {
            if (shaMap.containsKey(appId)) {
                launchWearApp(appId);
            } else {
                LOG.warn("Rpk {} not installed, known: {}", appId, shaMap.keySet());
                pendingMessages.remove(appId);
                if (MessagesFocus.concerne(appId)) MessagesFocus.absente();
            }
        }
        awaitingList.clear();
    }

    private void onWearAppLaunched(final RpkInfoList app) {
        if (MessagesFocus.concerne(app.getId())) {
            MessagesFocus.lancee();
            MessagesFocus.demandee();
            sendPhoneAppConnected(app);
            MessagesFocus.repondue();
        }
        sendPending(app, "app ouverte");
    }

    private void sendPhoneAppConnected(final RpkInfoList app) {
        getSupport().sendCommand("phone app connected " + app.getId(), buildSessionEndCommand(rpkRef(app.getId(), app.getSha())));
    }

    private void sendPendingWithStatus(final RpkInfoList app, final String detail) {
        if (!pendingMessages.containsKey(app.getId())) return;
        sendPhoneAppConnected(app);
        sendPending(app, detail);
    }

    private void sendPending(final RpkInfoList app, final String detail) {
        final Queue<byte[]> payloads = pendingMessages.remove(app.getId());
        if (payloads == null) {
            LOG.debug("Wear app {} launched, no pending message", app.getId());
            return;
        }
        final RpkInfoList ref = rpkRef(app.getId(), app.getSha());
        for (final byte[] payload : payloads) {
            getSupport().sendCommand("wear app message " + app.getId(), buildMessageCommand(ref, payload));
            if (MessagesFocus.concerne(app.getId())) MessagesFocus.envoye(payload, detail);
        }
        // Focus was told the phone app is connected before the messages
        if (MessagesFocus.concerne(app.getId())) return;
        getSupport().sendCommand("wear app session end " + app.getId(), buildSessionEndCommand(ref));
    }

    @Override
    public void onDisconnect() {
        // Otherwise messages from before the disconnect would go out with the next one, possibly much later
        pendingMessages.clear();
        awaitingList.clear();
        if (launchTimeout != null) launchTimeout.removeCallbacksAndMessages(null);
    }

    static RpkInfoList rpkRef(final String id, final ByteString sha) {
        return RpkInfoList.newBuilder().setId(id).setSha(sha).build();
    }

    static XiaomiProto.Command buildLaunchCommand(final RpkInfoList app, final String wearPackage) {
        return XiaomiProto.Command.newBuilder()
                .setType(COMMAND_TYPE)
                .setSubtype(CMD_RPK_LAUNCH)
                .setRpk(Rpk.newBuilder().setRpkLaunch(RpkLaunch.newBuilder().setApp(app).setWearPackage(wearPackage)))
                .build();
    }

    static XiaomiProto.Command buildMessageCommand(final RpkInfoList app, final byte[] payload) {
        return XiaomiProto.Command.newBuilder()
                .setType(COMMAND_TYPE)
                .setSubtype(CMD_RPK_MESSAGE)
                .setRpk(Rpk.newBuilder().setRpkMessage(RpkMessage.newBuilder().setApp(app).setPayload(ByteString.copyFrom(payload))))
                .build();
    }

    static XiaomiProto.Command buildSessionEndCommand(final RpkInfoList app) {
        return XiaomiProto.Command.newBuilder()
                .setType(COMMAND_TYPE)
                .setSubtype(CMD_RPK_SESSION_END)
                .setRpk(Rpk.newBuilder().setRpkSessionEnd(RpkSessionEnd.newBuilder().setApp(app).setUnknown2(1)))
                .build();
    }

    public void requestRpkList() {
        getSupport().sendCommand("request rpk list", COMMAND_TYPE, CMD_RPK_LIST);
    }

    public void deleteRpk(UUID uuid) {
        for (GBDeviceApp app : apps) {
            if (app.getUUID().equals(uuid)) {
                String packageName = app.getCreator();
                ByteString sha = shaMap.get(packageName);
                LOG.debug("Deleting rpk: id={}", packageName);
                getSupport().sendCommand("delete rpk",
                        XiaomiProto.Command.newBuilder()
                                .setType(COMMAND_TYPE)
                                .setSubtype(CMD_RPK_DELETE)
                                .setRpk(Rpk.newBuilder()
                                        .setRpkDel(
                                                RpkInfoList.newBuilder()
                                                        .setId(packageName)
                                                        .setSha(sha)
                                        )
                                )
                                .build());
                // Band sends no response to delete — request list immediately after
                requestRpkList();
                return;
            }
        }
        LOG.warn("Unknown rpk uuid {}", uuid);
    }

    public void installRpk(final XiaomiFWHelper fwHelper) {
        assert fwHelper.isValid();
        assert fwHelper.isRpk();

        this.fwHelper = fwHelper;

        LOG.debug("Sending install request for rpk: id={}, versionCode={}, size={}", fwHelper.getId(), fwHelper.getVersionCode(), fwHelper.getBytes().length);
        getSupport().sendCommand("install rpk " + fwHelper.getId(),
                XiaomiProto.Command.newBuilder()
                        .setType(COMMAND_TYPE)
                        .setSubtype(CMD_RPK_INSTALL)
                        .setRpk(Rpk.newBuilder()
                                .setRpkInfo(
                                        RpkInfo.newBuilder()
                                                .setId(fwHelper.getId())
                                                .setUnknown2(fwHelper.getVersionCode())
                                                .setSize(fwHelper.getBytes().length)
                                ))
                        .build());
    }

    private void handleRpkList(final RpkList rpkList) {
        LOG.debug("Got {} rpks", rpkList.getRpkInfoCount());
        apps.clear();
        shaMap.clear();
        final List<AppliMontre> applis = new ArrayList<>();
        for (var info : rpkList.getRpkInfoList()) {
            shaMap.put(info.getId(), info.getSha());
            String packageName = info.getId();
            String appName = info.getName();

            GBDeviceApp gbDeviceApp = new GBDeviceApp(UUID.nameUUIDFromBytes(packageName.getBytes()), appName, packageName, "", GBDeviceApp.Type.APP_GENERIC);
            apps.add(gbDeviceApp);
            applis.add(new AppliMontre(packageName, appName));
        }
        AppsMontre.recu(applis);
        final List<GBDeviceApp> appsAndFaces = new ArrayList<>(apps);
        appsAndFaces.addAll(getSupport().getWatchfaceService().getInstalledFacesCache());
        final GBDeviceEventAppInfo appInfoCmd = new GBDeviceEventAppInfo();
        appInfoCmd.apps = appsAndFaces.toArray(new GBDeviceApp[0]);
        getSupport().evaluateGBDeviceEvent(appInfoCmd);

        launchAwaitingApps();
    }


    @Override
    public void onUploadFinish(final boolean success) {
        final int notificationMessage = success ? R.string.uploadrpkoperation_complete : R.string.uploadrpkoperation_failed;
        AppsMontre.envoyee(success);

        onUploadProgress(notificationMessage, 100, false);

        if (getSupport().getConnectionSpecificSupport() != null) {
            getSupport().getConnectionSpecificSupport().runOnQueue("rpk upload finish", () -> {
                LOG.debug("Rpk upload finished: {}", success);
                getSupport().getDataUploadService().setCallback(null);
                unsetDeviceBusy();

                // List refresh is triggered by CMD_RPK_INSTALLED notification from the band

                fwHelper = null;
            });
        }
    }

    @Override
    public void onUploadProgress(final int progressPercent) {
        AppsMontre.progression(progressPercent);
        onUploadProgress(R.string.uploadwatchfaceoperation_in_progress, progressPercent, true);
    }

    private void onUploadProgress(final int stringResource, final int progressPercent, final boolean ongoing) {
        if (getSupport().getConnectionSpecificSupport() != null)
            getSupport().getConnectionSpecificSupport().onUploadProgress(stringResource, progressPercent, ongoing);
    }

    private void setDeviceBusy() {
        final GBDevice device = getSupport().getDevice();
        device.setBusyTask(R.string.uploading_rpk, getSupport().getContext());
        device.sendDeviceUpdateIntent(getSupport().getContext());
    }

    private void unsetDeviceBusy() {
        final GBDevice device = getSupport().getDevice();
        if (device != null && device.isConnected()) {
            if (device.isBusy()) {
                device.unsetBusyTask();
                device.sendDeviceUpdateIntent(getSupport().getContext());
            }
            device.sendDeviceUpdateIntent(getSupport().getContext());
        }
    }

    public Collection<? extends GBDeviceApp> getInstalledAppsCache() {
        return Collections.unmodifiableList(apps);
    }
}
