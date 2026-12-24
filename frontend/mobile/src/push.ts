import * as Device from "expo-device";
import * as Notifications from "expo-notifications";
import Constants from "expo-constants";
import { Platform } from "react-native";
import { api } from "./api";

/**
 * Asks for notification permission once and registers this phone's Expo push token with the server, which delivers through
 * Expo when PUSH_PROVIDER=expo. Needs a real device and the app's EAS project id (app.json: expo.extra.eas.projectId).
 * NOT TESTED ON A DEVICE: this code has only been typechecked and bundled.
 */
export async function registerForPush(): Promise<string> {
  if (!Device.isDevice) return "Notifications need a real phone, not an emulator.";
  const projectId = (Constants.expoConfig?.extra as any)?.eas?.projectId ?? (Constants as any).easConfig?.projectId;
  if (!projectId) return "Notifications are not set up in this build (no EAS project id).";
  let { status } = await Notifications.getPermissionsAsync();
  if (status !== "granted") status = (await Notifications.requestPermissionsAsync()).status;
  if (status !== "granted") return "Notifications are off. You can switch them on in your phone's settings.";
  if (Platform.OS === "android") await Notifications.setNotificationChannelAsync("default", { name: "Reminders", importance: Notifications.AndroidImportance.DEFAULT });
  const token = (await Notifications.getExpoPushTokenAsync({ projectId })).data;
  const r = await api<{ note: string }>("POST", "/me/devices", { platform: Platform.OS === "ios" ? "IOS" : "ANDROID", pushToken: token, appVersion: Constants.expoConfig?.version ?? null });
  return r.note;
}
