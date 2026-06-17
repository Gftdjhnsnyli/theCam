package com.example.thecam;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.ScaleGestureDetector;
import android.view.View;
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
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.thecam.databinding.ActivityMainBinding;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private ImageCapture imageCapture;
    private Camera camera;
    private ExecutorService cameraExecutor;
    private File tempPhotoFile;
    private static final String TAG = "MainActivity";

    private final ActivityResultLauncher<String> requestPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), isGranted -> {
                if (isGranted) {
                    startCamera();
                } else {
                    Toast.makeText(this, "Permissions not granted by the user.", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        applyWindowInsets();

        if (allPermissionsGranted()) {
            startCamera();
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA);
        }

        setupListeners();
        cameraExecutor = Executors.newSingleThreadExecutor();
    }

    /**
     * Calibration for different screen sizes and system bars (status bar, notch, nav bar).
     * This ensures the UI elements are always within the "Safe Area".
     */
    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            
            // Apply top inset (Status bar/Notch) to the AppBar
            binding.appBarLayout.setPadding(0, insets.top, 0, 0);
            
            // Apply bottom inset (Navigation bar) to the Controls and Preview Plane
            binding.controlsLayout.setPadding(
                    binding.controlsLayout.getPaddingLeft(),
                    binding.controlsLayout.getPaddingTop(),
                    binding.controlsLayout.getPaddingRight(),
                    insets.bottom + 32 // Original 32dp + navigation bar height
            );
            
            binding.previewControls.setPadding(
                    binding.previewControls.getPaddingLeft(),
                    binding.previewControls.getPaddingTop(),
                    binding.previewControls.getPaddingRight(),
                    insets.bottom + 32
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

        setupZoom();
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

    private void startCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);

        cameraProviderFuture.addListener(() -> {
            try {
                ProcessCameraProvider cameraProvider = cameraProviderFuture.get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(binding.viewFinder.getSurfaceProvider());

                imageCapture = new ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build();

                CameraSelector cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA;

                cameraProvider.unbindAll();
                camera = cameraProvider.bindToLifecycle(this, cameraSelector, preview, imageCapture);

            } catch (ExecutionException | InterruptedException e) {
                Log.e(TAG, "Use case binding failed", e);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void takePhoto() {
        if (imageCapture == null) return;

        try {
            File cacheDir = getExternalCacheDir();
            if (cacheDir == null) cacheDir = getCacheDir();
            tempPhotoFile = File.createTempFile("TEMP_", ".jpg", cacheDir);
        } catch (IOException e) {
            Log.e(TAG, "Error creating temp file", e);
            return;
        }

        ImageCapture.OutputFileOptions outputOptions = new ImageCapture.OutputFileOptions
                .Builder(tempPhotoFile)
                .build();

        imageCapture.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(this),
                new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(@NonNull ImageCapture.OutputFileResults output) {
                        showCapturedImage(tempPhotoFile);
                    }

                    @Override
                    public void onError(@NonNull ImageCaptureException exc) {
                        Log.e(TAG, "Photo capture failed: " + exc.getMessage(), exc);
                        if (tempPhotoFile != null && tempPhotoFile.exists()) {
                            tempPhotoFile.delete();
                        }
                    }
                }
        );
    }

    private void showCapturedImage(File file) {
        binding.previewPlane.setVisibility(View.VISIBLE);
        binding.capturedImageView.setImageURI(Uri.fromFile(file));
        
        binding.controlsLayout.setVisibility(View.GONE);
        binding.appBarLayout.setVisibility(View.GONE);
    }

    private void savePhotoToGallery() {
        if (tempPhotoFile == null || !tempPhotoFile.exists()) return;

        File storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (storageDir == null) return;
        
        if (!storageDir.exists() && !storageDir.mkdirs()) {
            Log.e(TAG, "Failed to create directory");
        }

        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File permanentFile = new File(storageDir, "IMG_" + timeStamp + ".jpg");

        try (InputStream in = new FileInputStream(tempPhotoFile);
             OutputStream out = new FileOutputStream(permanentFile)) {
            
            byte[] buf = new byte[4096];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
            
            if (tempPhotoFile.delete()) {
                tempPhotoFile = null;
            }
            Toast.makeText(this, "Saved to App Gallery!", Toast.LENGTH_SHORT).show();
            resetToCamera();
        } catch (IOException e) {
            Log.e(TAG, "Failed to copy photo", e);
        }
    }

    private void resetToCamera() {
        if (tempPhotoFile != null && tempPhotoFile.exists()) {
            tempPhotoFile.delete();
            tempPhotoFile = null;
        }
        binding.previewPlane.setVisibility(View.GONE);
        
        binding.controlsLayout.setVisibility(View.VISIBLE);
        binding.appBarLayout.setVisibility(View.VISIBLE);
    }

    private void sharePhoto() {
        if (tempPhotoFile == null || !tempPhotoFile.exists()) return;
        
        Uri uri = FileProvider.getUriForFile(this, "com.example.thecam.fileprovider", tempPhotoFile);
        
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("image/jpeg");
        shareIntent.putExtra(Intent.EXTRA_STREAM, uri);
        shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(shareIntent, "Share Photo"));
    }

    private boolean allPermissionsGranted() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
        if (tempPhotoFile != null && tempPhotoFile.exists()) {
            tempPhotoFile.delete();
        }
    }
}
