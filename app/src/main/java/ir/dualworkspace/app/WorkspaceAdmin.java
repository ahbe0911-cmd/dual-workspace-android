package ir.dualworkspace.app;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
public final class WorkspaceAdmin extends DeviceAdminReceiver {
    @Override public void onProfileProvisioningComplete(Context context, Intent intent) {
        DevicePolicyManager manager=context.getSystemService(DevicePolicyManager.class);
        ComponentName admin=new ComponentName(context,WorkspaceAdmin.class);
        if(manager!=null && manager.isProfileOwnerApp(context.getPackageName())){
            manager.setProfileName(admin,"Dual Workspace");
            manager.setProfileEnabled(admin);
        }
    }
}
