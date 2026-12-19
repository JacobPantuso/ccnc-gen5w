package com.hkmc.intent.action;

/**
 * ccNC Camera's screen under the one class name the camview LivePatch step can look for. The patched stock camera app
 * (HKMC_RearCamera) keeps its own screen hidden out of P only while the top activity's class name is exactly this: the
 * odex can't hold a new string, and this is one it already has (the action stock broadcasts when its screen comes up).
 * No real activity has this name. Opened only by {@link dev.ccnc.camera.CamView}.
 */
public class CAMERA_APP_START extends dev.ccnc.camera.CameraActivity {
}
