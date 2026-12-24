import * as BackgroundTask from "expo-background-task";
import * as TaskManager from "expo-task-manager";
import { AppState } from "react-native";
import { syncNow } from "./offline";
import { getSettings, loadSettings } from "./settings";

/**
 * OFF-01 background sync: answers made offline are sent when the operating system wakes the app (at most every 30 minutes,
 * usually much less often; iOS decides when) and whenever the app comes back to the foreground. The server scores every answer
 * and ignores duplicates by clientEventId, so a sync that runs twice is harmless. Downloads are only refreshed by the student
 * (they can be large). Written and typechecked only: never run on a phone.
 */
export const SYNC_TASK = "neetiitpro-offline-sync";

// must be defined at module load, before the app renders (the OS can start the app just to run it)
TaskManager.defineTask(SYNC_TASK, async () => {
  try {
    const s = await loadSettings();
    if (!s.backgroundSync) return BackgroundTask.BackgroundTaskResult.Success;
    await syncNow("background");
    return BackgroundTask.BackgroundTaskResult.Success;
  } catch { return BackgroundTask.BackgroundTaskResult.Failed; }
});

/** Registers or removes the OS task to match the setting; also syncs when the app returns to the foreground. */
export async function applyBackgroundSync(enabled: boolean): Promise<string> {
  try {
    const registered = await TaskManager.isTaskRegisteredAsync(SYNC_TASK);
    if (enabled && !registered) await BackgroundTask.registerTaskAsync(SYNC_TASK, { minimumInterval: 30 });
    if (!enabled && registered) await BackgroundTask.unregisterTaskAsync(SYNC_TASK);
    const status = await BackgroundTask.getStatusAsync();
    return status === BackgroundTask.BackgroundTaskStatus.Available ? (enabled ? "Background sync is on." : "Background sync is off.") : "This phone does not allow background tasks for the app; answers are sent when you open it.";
  } catch { return "Background sync could not be set up on this phone; answers are sent when you open the app."; }
}

let listening = false;
export function syncOnForeground() {
  if (listening) return; listening = true;
  AppState.addEventListener("change", (st) => { if (st === "active" && getSettings().backgroundSync) syncNow("foreground").catch(() => undefined); });
}
