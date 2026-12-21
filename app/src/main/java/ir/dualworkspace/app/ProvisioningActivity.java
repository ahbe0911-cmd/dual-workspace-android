package ir.dualworkspace.app;
import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.os.Bundle;
public final class ProvisioningActivity extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        Intent result=new Intent();
        if(DevicePolicyManager.ACTION_GET_PROVISIONING_MODE.equals(getIntent().getAction())){
            java.util.ArrayList<Integer> allowed=getIntent().getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES);
            if(allowed==null||!allowed.contains(DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE)){
                setResult(RESULT_CANCELED);finish();return;
            }
            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE,DevicePolicyManager.PROVISIONING_MODE_MANAGED_PROFILE);
        }else if(!DevicePolicyManager.ACTION_ADMIN_POLICY_COMPLIANCE.equals(getIntent().getAction())){
            setResult(RESULT_CANCELED);finish();return;
        }
        setResult(RESULT_OK,result);finish();
    }
}
