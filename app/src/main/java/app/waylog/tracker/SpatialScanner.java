package app.waylog.tracker;

import android.content.Context;
import android.media.Image;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import com.google.ar.core.Anchor;
import com.google.ar.core.Camera;
import com.google.ar.core.CameraIntrinsics;
import com.google.ar.core.Config;
import com.google.ar.core.Frame;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.NotYetAvailableException;

import java.util.List;
import java.util.Collections;
import java.util.function.BooleanSupplier;

/** One foreground-only ARCore session on a private EGL context. Never samples or saves the camera texture. */
final class SpatialScanner {
    interface Listener {
        void preview(String status, List<SpatialCloud.Point> points);
        void ended(String status, List<SpatialCloud.Point> points);
    }
    private final Context context;
    private final BooleanSupplier allowed;
    private final Listener listener;
    private final HandlerThread thread = new HandlerThread("Waylog Spatial");
    private final SpatialCloud cloud = new SpatialCloud();
    private Handler worker;
    private volatile boolean stopping, discard;
    private boolean ended, resumed;
    private long startAt, lastPreview;
    private Session session;
    private Anchor origin;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext gl = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private int texture;

    SpatialScanner(Context context, BooleanSupplier allowed, Listener listener) {
        this.context=context.getApplicationContext(); this.allowed=allowed; this.listener=listener;
    }
    void start() {
        thread.start(); worker=new Handler(thread.getLooper()); worker.post(this::setup);
    }
    void stop(boolean discardGeometry) {
        if (discardGeometry) discard = true;
        stopping = true;
        if (worker!=null) worker.post(() -> finish(discard ? "Scan discarded." : "Scan stopped."));
    }
    private boolean permitted() { return !stopping && allowed.getAsBoolean(); }
    private void setup() {
        try {
            if (!permitted()) { discard=true; finish("Scan cancelled."); return; }
            session = new Session(context);
            if (!session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                finish("Raw Depth is not supported on this camera. Use motion mapping instead."); return;
            }
            Config config=session.getConfig();
            config.setDepthMode(Config.DepthMode.AUTOMATIC);
            config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
            config.setCloudAnchorMode(Config.CloudAnchorMode.DISABLED);
            config.setGeospatialMode(Config.GeospatialMode.DISABLED);
            config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);
            config.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
            session.configure(config);
            initGl();
            session.setCameraTextureName(texture);
            if (!permitted()) { discard=true; finish("Scan cancelled."); return; }
            session.resume(); resumed=true;
            startAt=SystemClock.elapsedRealtime(); frame();
        } catch (Exception | LinkageError ex) {
            discard=true; finish("Camera/depth could not start. Check camera permission and Google Play Services for AR.");
        }
    }
    private void frame() {
        if (ended) return;
        if (stopping) { finish(discard?"Scan discarded.":"Scan stopped."); return; }
        if (!permitted()) { discard=true; finish("Scan discarded because GPS recording or privacy state changed."); return; }
        long now=SystemClock.elapsedRealtime();
        if (now-startAt>=180_000 || cloud.full()) { finish("Scan limit reached. Review or export the points."); return; }
        String status="Move slowly and aim at textured surfaces. Waiting for fresh depth…";
        try {
            Frame f=session.update(); Camera camera=f.getCamera();
            if (camera.getTrackingState()==TrackingState.TRACKING && f.getTimestamp()>0) {
                Pose pose=camera.getPose();
                if (origin==null) origin=session.createAnchor(Pose.makeTranslation(pose.getTranslation()));
                if (origin.getTrackingState()==TrackingState.TRACKING) {
                    try (Image depth=f.acquireRawDepthImage16Bits(); Image confidence=f.acquireRawDepthConfidenceImage()) {
                        if (depth.getWidth()==confidence.getWidth() && depth.getHeight()==confidence.getHeight()) {
                            CameraIntrinsics k=camera.getTextureIntrinsics();
                            float[] focal=k.getFocalLength(), center=k.getPrincipalPoint(); int[] dims=k.getImageDimensions();
                            float[] matrix=new float[16]; origin.getPose().inverse().compose(pose).toMatrix(matrix,0);
                            Image.Plane d=depth.getPlanes()[0], c=confidence.getPlanes()[0];
                            int added=cloud.addFrame(f.getTimestamp(),depth.getTimestamp(),confidence.getTimestamp(),depth.getWidth(),depth.getHeight(),
                                    d.getBuffer(),d.getRowStride(),d.getPixelStride(),c.getBuffer(),c.getRowStride(),c.getPixelStride(),
                                    focal[0],focal[1],center[0],center[1],dims[0],dims[1],matrix);
                            if (added>0) status="Scanning geometry. Move slowly and keep the camera unobstructed.";
                        }
                    } catch (NotYetAvailableException ignored) { /* No fresh image yet; do not invent points. */ }
                } else status="Local tracking lost. Move slowly until tracking returns.";
            } else status="Local tracking unavailable. Light the area and move slowly.";
            if (now-lastPreview>=500) { lastPreview=now; listener.preview(status,cloud.snapshot()); }
            worker.postDelayed(this::frame,100);
        } catch (Exception | LinkageError ex) {
            discard=true; finish("Scan interrupted. Camera or ARCore became unavailable; no model was saved.");
        }
    }
    private void initGl() {
        display=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version=new int[2];
        if (display==EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display,version,0,version,1)) throw new IllegalStateException("EGL unavailable");
        int[] attrs={EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_NONE};
        EGLConfig[] configs=new EGLConfig[1]; int[] count=new int[1];
        if (!EGL14.eglChooseConfig(display,attrs,0,configs,0,1,count,0)||count[0]==0) throw new IllegalStateException("No EGL config");
        gl=EGL14.eglCreateContext(display,configs[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
        surface=EGL14.eglCreatePbufferSurface(display,configs[0],new int[]{EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE},0);
        if (gl==EGL14.EGL_NO_CONTEXT||surface==EGL14.EGL_NO_SURFACE||!EGL14.eglMakeCurrent(display,surface,surface,gl)) throw new IllegalStateException("No EGL surface");
        int[] names=new int[1]; GLES20.glGenTextures(1,names,0); texture=names[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,texture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
        if (texture==0||GLES20.glGetError()!=GLES20.GL_NO_ERROR) throw new IllegalStateException("No camera texture");
    }
    private void finish(String status) {
        if (ended) return; ended=true; worker.removeCallbacksAndMessages(null);
        if (origin!=null) try {origin.detach();} catch (RuntimeException ignored) {}
        if (session!=null) {
            if (resumed) try {session.pause();} catch (RuntimeException ignored) {}
            try {session.close();} catch (RuntimeException ignored) {}
        }
        if (display!=EGL14.EGL_NO_DISPLAY) {
            if (texture!=0) GLES20.glDeleteTextures(1,new int[]{texture},0);
            EGL14.eglMakeCurrent(display,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
            if (surface!=EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display,surface);
            if (gl!=EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display,gl);
            EGL14.eglTerminate(display);
        }
        listener.ended(status,discard?Collections.emptyList():cloud.snapshot()); thread.quitSafely();
    }
}
