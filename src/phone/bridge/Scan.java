package phone.bridge;

import android.app.*;
import android.content.*;
import android.hardware.Camera;
import android.os.Bundle;
import android.view.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

public class Scan extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {
    Camera camera;
    boolean done;
    public void onCreate(Bundle b) {
        super.onCreate(b);
        SurfaceView preview = new SurfaceView(this);
        setContentView(preview);
        preview.getHolder().addCallback(this);
    }
    public void surfaceCreated(SurfaceHolder holder) {
        try {
            camera = Camera.open();
            Camera.Parameters p = camera.getParameters();
            if (p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                camera.setParameters(p);
            }
            camera.setDisplayOrientation(90);
            camera.setPreviewDisplay(holder);
            camera.setPreviewCallback(this);
            camera.startPreview();
        } catch (Exception e) { finish(); }
    }
    public void surfaceChanged(SurfaceHolder h,int f,int w,int height) {}
    public void surfaceDestroyed(SurfaceHolder h) {
        if (camera != null) { camera.setPreviewCallback(null); camera.release(); camera = null; }
    }
    public void onPreviewFrame(byte[] pixels, Camera c) {
        if (done || pixels == null) return;
        Camera.Size s = c.getParameters().getPreviewSize();
        try {
            LuminanceSource src = new PlanarYUVLuminanceSource(pixels,s.width,s.height,0,0,s.width,s.height,false);
            String code = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(src))).getText();
            done = true;
            setResult(RESULT_OK,new Intent().putExtra("code",code));
            finish();
        } catch (ReaderException ignored) {}
    }
}
