package com.example.thecam;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.RenderEffect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.core.ZoomState;
import androidx.camera.extensions.ExtensionMode;
import androidx.camera.extensions.ExtensionsManager;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.thecam.databinding.ActivityMainBinding;
import com.google.android.material.button.MaterialButton;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private ImageCapture imageCapture;
    private Camera camera;
    private ExecutorService cameraExecutor;
    private File tempPhotoFile;
    private ProcessCameraProvider cameraProvider;
    private ExtensionsManager extensionsManager;
    
    private int currentExtensionMode = ExtensionMode.NONE;
    private String currentSoftwareFilter = "Normal";
    
    // Adjustments
    private float brightnessValue = 0f;
    private float contrastValue = 1.0f;
    private float saturationValue = 1.0f;
    
    private static final String TAG = "MainActivity";

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    initializeCamera();
                } else {
                    Toast.makeText(this, "Permissions not granted.", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        applyWindowInsets();

        if (allPermissionsGranted()) {
            initializeCamera();
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA);
        }

        setupListeners();
        cameraExecutor = Executors.newSingleThreadExecutor();
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.appBarLayout.setPadding(0, insets.top, 0, 0);
            
            int bottomPadding = insets.bottom + 32;
            binding.controlsLayout.setPadding(
                    binding.controlsLayout.getPaddingLeft(),
                    binding.controlsLayout.getPaddingTop(),
                    binding.controlsLayout.getPaddingRight(),
                    bottomPadding
            );
            
            binding.previewControls.setPadding(
                    binding.previewControls.getPaddingLeft(),
                    binding.previewControls.getPaddingTop(),
                    binding.previewControls.getPaddingRight(),
                    bottomPadding
            );

            return WindowInsetsCompat.CONSUMED;
        });
    }

    private void setupListeners() {
        binding.takePhotoButton.setOnClickListener(v -> takePhoto());
        binding.btnBack.setOnClickListener(v -> resetToCamera());
        binding.btnSave.setOnClickListener(v -> savePhotoToGallery());
        binding.btnShare.setOnClickListener(v -> sharePhoto());
        
        binding.btnGallery.setOnClickListener(v -> {
            Intent intent = new Intent(this, GalleryActivity.class);
            startActivity(intent);
        });

        binding.btnFilter.setOnClickListener(v -> {
            binding.adjustmentLayout.setVisibility(View.GONE);
            binding.filterScrollView.setVisibility(
                    binding.filterScrollView.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });

        binding.btnAdjust.setOnClickListener(v -> {
            binding.filterScrollView.setVisibility(View.GONE);
            binding.adjustmentLayout.setVisibility(
                    binding.adjustmentLayout.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });

        // Sliders
        binding.sliderBrightness.addOnChangeListener((slider, value, fromUser) -> {
            brightnessValue = value;
            if (camera != null) {
                // Approximate brightness using exposure
                int range = camera.getCameraInfo().getExposureState().getExposureCompensationRange().getUpper();
                camera.getCameraControl().setExposureCompensationIndex((int)(value * range));
            }
        });

        binding.sliderContrast.addOnChangeListener((slider, value, fromUser) -> {
            contrastValue = value;
            updateLiveFilters();
        });
        
        binding.sliderSaturation.addOnChangeListener((slider, value, fromUser) -> {
            saturationValue = value;
            updateLiveFilters();
        });

        setupZoom();
    }

    private void updateLiveFilters() {
        // RenderEffect is available from API 31 (S)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ColorMatrix cm = getCombinedMatrix();
            // We apply it to the entire ConstraintLayout or specifically the PreviewView
            binding.viewFinder.setRenderEffect(RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm)));
            Log.d(TAG, "RenderEffect applied: " + currentSoftwareFilter + ", contrast=" + contrastValue);
        } else {
            // For older versions, we might need a different approach (like a TextureView overlay)
            // But since your minSdk is 35, this is always true.
            ColorMatrix cm = getCombinedMatrix();
            binding.viewFinder.setRenderEffect(RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm)));
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupZoom() {
        ScaleGestureDetector scaleGestureDetector = new ScaleGestureDetector(this, 
                new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                if (camera != null) {
                    ZoomState zoomState = camera.getCameraInfo().getZoomState().getValue();
                    if (zoomState != null) {
                        float currentZoomRatio = zoomState.getZoomRatio();
                        float delta = detector.getScaleFactor();
                        camera.getCameraControl().setZoomRatio(currentZoomRatio * delta);
                    }
                }
                return true;
            }
        });

        binding.viewFinder.setOnTouchListener((v, event) -> {
            scaleGestureDetector.onTouchEvent(event);
            return true;
        });
    }

    private void initializeCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                cameraProvider = cameraProviderFuture.get();
                
                ExtensionsManager.getInstanceAsync(this, cameraProvider).addListener(() -> {
                    try {
                        extensionsManager = ExtensionsManager.getInstanceAsync(this, cameraProvider).get();
                        setupFilterButtons();
                        startCamera();
                    } catch (Exception e) {
                        Log.e(TAG, "Extensions init failed", e);
                        setupFilterButtons();
                        startCamera();
                    }
                }, ContextCompat.getMainExecutor(this));

            } catch (Exception e) {
                Log.e(TAG, "Camera init failed", e);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void setupFilterButtons() {
        runOnUiThread(() -> {
            binding.filterOptionsLayout.removeAllViews();
            
            // Software Filters
            addSoftwareFilterButton("Normal");
            addSoftwareFilterButton(getString(R.string.filter_bw));
            addSoftwareFilterButton(getString(R.string.filter_vintage));
            addSoftwareFilterButton(getString(R.string.filter_cinematic));
            addSoftwareFilterButton(getString(R.string.filter_vivid));

            // Hardware Extensions (Only show if available)
            if (extensionsManager != null) {
                CameraSelector baseSelector = CameraSelector.DEFAULT_BACK_CAMERA;
                if (extensionsManager.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH)) {
                    addExtensionButton(getString(R.string.filter_bokeh), ExtensionMode.BOKEH);
                }
                if (extensionsManager.isExtensionAvailable(baseSelector, ExtensionMode.HDR)) {
                    addExtensionButton(getString(R.string.filter_hdr), ExtensionMode.HDR);
                }
                if (extensionsManager.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT)) {
                    addExtensionButton(getString(R.string.filter_night), ExtensionMode.NIGHT);
                }
            }
        });
    }

    private void addSoftwareFilterButton(String label) {
        MaterialButton button = createBaseFilterButton(label);
        button.setOnClickListener(v -> {
            currentSoftwareFilter = label;
            currentExtensionMode = ExtensionMode.NONE;
            updateLiveFilters();
            Toast.makeText(this, "Filter: " + label, Toast.LENGTH_SHORT).show();
        });
        binding.filterOptionsLayout.addView(button);
    }

    private void addExtensionButton(String label, int mode) {
        MaterialButton button = createBaseFilterButton(label);
        button.setOnClickListener(v -> {
            currentExtensionMode = mode;
            currentSoftwareFilter = "Normal";
            startCamera(); // Extensions require a new camera session
            Toast.makeText(this, "Hardware mode: " + label, Toast.LENGTH_SHORT).show();
        });
        binding.filterOptionsLayout.addView(button);
    }

    private MaterialButton createBaseFilterButton(String label) {
        MaterialButton button = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
        button.setText(label);
        button.setTextColor(android.graphics.Color.WHITE);
        button.setStrokeColorResource(android.R.color.white);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(8, 0, 8, 0);
        button.setLayoutParams(params);
        return button;
    }

    private void startCamera() {
        if (cameraProvider == null) return;

        CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;
        
        if (extensionsManager != null && currentExtensionMode != ExtensionMode.NONE) {
            cameraSelector = extensionsManager.getExtensionEnabledCameraSelector(cameraSelector, currentExtensionMode);
        }

        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(binding.viewFinder.getSurfaceProvider());

        imageCapture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build();

        try {
            cameraProvider.unbindAll();
            camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageCapture);
            
            // Critical: Re-apply the RenderEffect whenever the camera is bound to the lifecycle
            binding.viewFinder.post(this::updateLiveFilters);
            
        } catch (Exception e) {
            Log.e(TAG, "Binding failed", e);
            if (currentExtensionMode != ExtensionMode.NONE) {
                currentExtensionMode = ExtensionMode.NONE;
                startCamera();
            }
        }
    }

    private void takePhoto() {
        if (imageCapture == null) return;
        try {
            tempPhotoFile = File.createTempFile("TEMP_", ".jpg", getExternalCacheDir());
        } catch (IOException e) { return; }

        imageCapture.takePicture(new ImageCapture.OutputFileOptions.Builder(tempPhotoFile).build(),
                ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
            @Override
            public void onImageSaved(@NonNull ImageCapture.OutputFileResults output) {
                processAndShowImage();
            }
            @Override
            public void onError(@NonNull ImageCaptureException exc) {
                Log.e(TAG, "Take photo failed", exc);
            }
        });
    }

    private void processAndShowImage() {
        Bitmap bitmap = BitmapFactory.decodeFile(tempPhotoFile.getAbsolutePath());
        if (bitmap == null) return;

        Bitmap enhanced = applyEffects(bitmap);
        
        try (FileOutputStream out = new FileOutputStream(tempPhotoFile)) {
            enhanced.compress(Bitmap.CompressFormat.JPEG, 100, out);
        } catch (IOException e) { Log.e(TAG, "Save enhanced failed", e); }

        runOnUiThread(() -> {
            binding.previewPlane.setVisibility(View.VISIBLE);
            binding.capturedImageView.setImageBitmap(enhanced);
            binding.controlsLayout.setVisibility(View.GONE);
            binding.appBarLayout.setVisibility(View.GONE);
            binding.filterScrollView.setVisibility(View.GONE);
            binding.adjustmentLayout.setVisibility(View.GONE);
        });
    }

    private ColorMatrix getCombinedMatrix() {
        ColorMatrix cm = new ColorMatrix();
        
        // 1. Saturation
        cm.setSaturation(saturationValue);

        // 2. Contrast around 128 midpoint
        float scale = contrastValue;
        float translate = (-.5f * scale + .5f) * 255f;
        float[] contrastMatrix = {
            scale, 0, 0, 0, translate,
            0, scale, 0, 0, translate,
            0, 0, scale, 0, translate,
            0, 0, 0, 1, 0
        };
        cm.postConcat(new ColorMatrix(contrastMatrix));

        // 3. Software Filters
        if (currentSoftwareFilter.equals(getString(R.string.filter_bw))) {
            ColorMatrix bw = new ColorMatrix();
            bw.setSaturation(0);
            cm.postConcat(bw);
        } else if (currentSoftwareFilter.equals(getString(R.string.filter_vintage))) {
            float[] sepia = {
                0.393f, 0.769f, 0.189f, 0, 0,
                0.349f, 0.686f, 0.168f, 0, 0,
                0.272f, 0.534f, 0.131f, 0, 0,
                0, 0, 0, 1, 0
            };
            cm.postConcat(new ColorMatrix(sepia));
        } else if (currentSoftwareFilter.equals(getString(R.string.filter_cinematic))) {
            float[] cinematic = {
                0.8f, 0.2f, 0.1f, 0, 20,
                0.1f, 1.0f, 0.1f, 0, 10,
                0.0f, 0.2f, 1.3f, 0, -10,
                0, 0, 0, 1, 0
            };
            cm.postConcat(new ColorMatrix(cinematic));
        } else if (currentSoftwareFilter.equals(getString(R.string.filter_vivid))) {
            ColorMatrix vivid = new ColorMatrix();
            vivid.setSaturation(1.8f);
            cm.postConcat(vivid);
        }

        return cm;
    }

    private Bitmap applyEffects(Bitmap src) {
        Bitmap.Config config = src.getConfig() != null ? src.getConfig() : Bitmap.Config.ARGB_8888;
        Bitmap dest = Bitmap.createBitmap(src.getWidth(), src.getHeight(), config);
        Canvas canvas = new Canvas(dest);
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(getCombinedMatrix()));
        canvas.drawBitmap(src, 0, 0, paint);
        return dest;
    }

    private void savePhotoToGallery() {
        if (tempPhotoFile == null || !tempPhotoFile.exists()) return;
        File storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File permanentFile = new File(storageDir, "IMG_" + timeStamp + ".jpg");

        try (InputStream in = new FileInputStream(tempPhotoFile);
             OutputStream out = new FileOutputStream(permanentFile)) {
            byte[] buf = new byte[4096];
            int len;
            while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
            Toast.makeText(this, "Saved to App Gallery!", Toast.LENGTH_SHORT).show();
            resetToCamera();
        } catch (IOException e) {
            Log.e(TAG, "Copy failed", e);
        }
    }

    private void resetToCamera() {
        if (tempPhotoFile != null && tempPhotoFile.exists()) tempPhotoFile.delete();
        binding.previewPlane.setVisibility(View.GONE);
        binding.controlsLayout.setVisibility(View.VISIBLE);
        binding.appBarLayout.setVisibility(View.VISIBLE);
        
        // Re-apply live preview filters
        updateLiveFilters();
    }

    private void sharePhoto() {
        if (tempPhotoFile == null || !tempPhotoFile.exists()) return;
        Uri uri = FileProvider.getUriForFile(this, "com.example.thecam.fileprovider", tempPhotoFile);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("image/jpeg");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, "Share Photo"));
    }

    private boolean allPermissionsGranted() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
    }
}
