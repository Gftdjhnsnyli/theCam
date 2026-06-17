package com.example.thecam;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.format.Formatter;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import com.example.thecam.databinding.ActivityPhotoPreviewBinding;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class PhotoPreviewActivity extends AppCompatActivity {

    public static final String EXTRA_PHOTO_LIST = "photo_list";
    public static final String EXTRA_START_INDEX = "start_index";
    
    private ActivityPhotoPreviewBinding binding;
    private List<File> photoFiles;
    private PreviewAdapter adapter;
    private boolean isUiVisible = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityPhotoPreviewBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Get data from intent
        List<String> paths = getIntent().getStringArrayListExtra(EXTRA_PHOTO_LIST);
        int startIndex = getIntent().getIntExtra(EXTRA_START_INDEX, 0);

        if (paths == null || paths.isEmpty()) {
            finish();
            return;
        }

        photoFiles = new ArrayList<>();
        for (String path : paths) {
            photoFiles.add(new File(path));
        }

        setupViewPager(startIndex);
        setupActions();
        
        // Navigation back
        binding.toolbar.setNavigationOnClickListener(v -> finish());
    }

    private void setupViewPager(int startIndex) {
        adapter = new PreviewAdapter(photoFiles);
        binding.viewPager.setAdapter(adapter);
        binding.viewPager.setCurrentItem(startIndex, false);
        
        updateToolbarTitle(startIndex);

        binding.viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                updateToolbarTitle(position);
            }
        });
    }

    private void updateToolbarTitle(int position) {
        binding.toolbar.setTitle((position + 1) + " / " + photoFiles.size());
    }

    private void setupActions() {
        binding.btnShare.setOnClickListener(v -> shareCurrentPhoto());
        binding.btnEdit.setOnClickListener(v -> editCurrentPhoto());
        binding.btnDelete.setOnClickListener(v -> confirmDelete());
        binding.btnInfo.setOnClickListener(v -> showInfo());
    }

    private void toggleUi() {
        isUiVisible = !isUiVisible;
        float alpha = isUiVisible ? 1.0f : 0.0f;
        binding.appBarLayout.animate().alpha(alpha).setDuration(200).start();
        binding.bottomCard.animate().alpha(alpha).setDuration(200).start();
        
        if (isUiVisible) {
            binding.appBarLayout.setVisibility(View.VISIBLE);
            binding.bottomCard.setVisibility(View.VISIBLE);
        } else {
            binding.appBarLayout.postDelayed(() -> {
                if (!isUiVisible) {
                    binding.appBarLayout.setVisibility(View.GONE);
                    binding.bottomCard.setVisibility(View.GONE);
                }
            }, 200);
        }
    }

    private File getCurrentFile() {
        return photoFiles.get(binding.viewPager.getCurrentItem());
    }

    private void shareCurrentPhoto() {
        File file = getCurrentFile();
        Uri uri = FileProvider.getUriForFile(this, "com.example.thecam.fileprovider", file);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, getString(R.string.share_photo)));
    }

    private void editCurrentPhoto() {
        File file = getCurrentFile();
        Uri uri = FileProvider.getUriForFile(this, "com.example.thecam.fileprovider", file);
        Intent intent = new Intent(Intent.ACTION_EDIT);
        intent.setDataAndType(uri, "image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(intent, "Edit with"));
        } catch (Exception e) {
            Toast.makeText(this, "No editor found", Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDelete() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("Delete Photo")
                .setMessage("Delete this photo from your app gallery?")
                .setPositiveButton("Delete", (dialog, which) -> deleteCurrentPhoto())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void deleteCurrentPhoto() {
        int currentPos = binding.viewPager.getCurrentItem();
        File file = photoFiles.get(currentPos);
        if (file.delete()) {
            photoFiles.remove(currentPos);
            if (photoFiles.isEmpty()) {
                finish();
            } else {
                adapter.notifyItemRemoved(currentPos);
                updateToolbarTitle(binding.viewPager.getCurrentItem());
            }
            Toast.makeText(this, "Photo deleted", Toast.LENGTH_SHORT).show();
        }
    }

    private void showInfo() {
        File file = getCurrentFile();
        String date = new SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(new Date(file.lastModified()));
        String size = Formatter.formatFileSize(this, file.length());
        
        new AlertDialog.Builder(this)
                .setTitle("Photo Details")
                .setMessage("Name: " + file.getName() + "\n" +
                           "Date: " + date + "\n" +
                           "Size: " + size + "\n" +
                           "Path: " + file.getAbsolutePath())
                .setPositiveButton("OK", null)
                .show();
    }

    private class PreviewAdapter extends RecyclerView.Adapter<PreviewAdapter.ViewHolder> {
        private final List<File> photos;

        PreviewAdapter(List<File> photos) {
            this.photos = photos;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_preview_photo, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            holder.imageView.setImageURI(Uri.fromFile(photos.get(position)));
            holder.imageView.setOnClickListener(v -> toggleUi());
        }

        @Override
        public int getItemCount() {
            return photos.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            ImageView imageView;
            ViewHolder(View itemView) {
                super(itemView);
                imageView = itemView.findViewById(R.id.previewImageView);
            }
        }
    }
}
