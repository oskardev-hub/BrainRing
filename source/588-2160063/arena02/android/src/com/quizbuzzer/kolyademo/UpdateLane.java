package com.quizbuzzer.kolyademo;
/** Read-only adapter over legacy operation owners. No UI or transport side effects. */
final class UpdateLane {
 static boolean firmwareBusy(MainActivity h){return UpdateCoordinator.firmwareBusy(h)||h.mini!=null&&h.mini.ota!=null;}
 static boolean operationsBusy(MainActivity h){return UpdateCoordinator.busy(h)||AppInstaller.busy();}
 static boolean transferBusy(MainActivity h){return operationsBusy(h)||h.mini!=null&&h.mini.ota!=null;}
 static boolean keepTransferAlive(MainActivity h){LocalWifiUpdater u=LocalWifiUpdater.get(h);return FactoryResetScreen.retained(h)||SignedFirmwareUploader.retained(h)||ManagedUpdateScreen.retained(h)||u!=null&&u.confirmed||h.otaNotice.manual.active()&&((ManagedUpdateScreen.get(h)!=null)||h.mini!=null&&h.mini.ota!=null);}
 private UpdateLane(){}
}
