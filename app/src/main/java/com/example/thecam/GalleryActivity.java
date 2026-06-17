package com.example.thecam;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.thecam.databinding.ActivityGalleryBinding;
import com.google.android.material.card.MaterialCardView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class GalleryActivity extends AppCompatActivity {

    private ActivityGalleryBinding binding;
    private PhotoAdapter adapter;
    private final List<File> photoFiles = new ArrayList<>();
    private final Set<File> selectedPhotos = new HashSet<>();
    private boolean isSelectionMode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        binding = ActivityGalleryBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        binding.toolbar.setNavigationOnClickListener(v -> {
            if (isSelectionMode) {
                exitSelectionMode();
            } else {
                getOnBackPressedDispatcher().onBackPressed();
            }
        });

        loadPhotos();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadPhotos();
    }

    private void loadPhotos() {
        File storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        photoFiles.clear();
        if (storageDir != null && storageDir.exists()) {
            File[] files = storageDir.listFiles((dir, name) -> name.endsWith(".jpg") || name.endsWith(".png"));
            if (files != null) {
                Arrays.sort(files, (f1, f2) -> Long.compare(f2.lastModified(), f1.lastModified()));
                photoFiles.addAll(Arrays.asList(files));
            }
        }

        if (photoFiles.isEmpty()) {
            binding.emptyView.setVisibility(View.VISIBLE);
            binding.recyclerView.setVisibility(View.GONE);
        } else {
            binding.emptyView.setVisibility(View.GONE);
            binding.recyclerView.setVisibility(View.VISIBLE);
            if (adapter == null) {
                binding.recyclerView.setLayoutManager(new GridLayoutManager(this, 3));
                adapter = new PhotoAdapter(photoFiles);
                binding.recyclerView.setAdapter(adapter);
            } else {
                adapter.notifyDataSetChanged();
            }
        }
        invalidateOptionsMenu();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_gallery, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        MenuItem selectAllItem = menu.findItem(R.id.action_select_all);
        MenuItem editItem = menu.findItem(R.id.action_edit);
        MenuItem shareItem = menu.findItem(R.id.action_share);
        MenuItem deleteItem = menu.findItem(R.id.action_delete);

        int selectionCount = selectedPhotos.size();
        
        selectAllItem.setVisible(isSelectionMode);
        if (isSelectionMode) {
            selectAllItem.setTitle(selectedPhotos.size() == photoFiles.size() ? R.string.deselect_all : R.string.select_all);
        }

        editItem.setVisible(selectionCount == 1);
        shareItem.setVisible(selectionCount > 0);
        deleteItem.setVisible(selectionCount > 0);

        if (isSelectionMode) {
            binding.toolbarTitle.setText(getString(R.string.selected_count, selectionCount));
        } else {
            binding.toolbarTitle.setText(R.string.app_gallery);
        }

        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_select_all) {
            toggleSelectAll();
            return true;
        } else if (id == R.id.action_edit) {
            editSelectedPhoto();
            return true;
        } else if (id == R.id.action_share) {
            shareSelectedPhotos();
            return true;
        } else if (id == R.id.action_delete) {
            confirmDeletion();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void toggleSelectAll() {
        if (selectedPhotos.size() == photoFiles.size()) {
            selectedPhotos.clear();
        } else {
            selectedPhotos.addAll(photoFiles);
        }
        adapter.notifyDataSetChanged();
        invalidateOptionsMenu();
    }

    private void editSelectedPhoto() {
        if (selectedPhotos.size() != 1) return;
        File file = selectedPhotos.iterator().next();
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

    private void shareSelectedPhotos() {
        if (selectedPhotos.isEmpty()) return;

        ArrayList<Uri> uris = new ArrayList<>();
        for (File file : selectedPhotos) {
            Uri uri = FileProvider.getUriForFile(this, "com.example.thecam.fileprovider", file);
            uris.add(uri);
        }

        Intent intent = new Intent();
        if (uris.size() == 1) {
            intent.setAction(Intent.ACTION_SEND);
            intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            intent.setAction(Intent.ACTION_SEND_MULTIPLE);
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, getString(R.string.share_photo)));
        exitSelectionMode();
    }

    private void confirmDeletion() {
        new AlertDialog.Builder(this)
                .setTitle("Delete Photos")
                .setMessage("Are you sure you want to delete " + selectedPhotos.size() + " photos?")
                .setPositiveButton("Delete", (dialog, which) -> deleteSelectedPhotos())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void deleteSelectedPhotos() {
        int count = 0;
        for (File file : selectedPhotos) {
            if (file.exists()) {
                if (file.delete()) {
                    count++;
                } else {
                    Log.e("GalleryActivity", "Failed to delete file: " + file.getAbsolutePath());
                }
            }
        }
        Toast.makeText(this, "Deleted " + count + " photos", Toast.LENGTH_SHORT).show();
        exitSelectionMode();
        loadPhotos();
    }

    private void exitSelectionMode() {
        isSelectionMode = false;
        selectedPhotos.clear();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        invalidateOptionsMenu();
    }

    private class PhotoAdapter extends RecyclerView.Adapter<PhotoAdapter.ViewHolder> {
        private final List<File> photos;

        PhotoAdapter(List<File> photos) {
            this.photos = photos;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_photo, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            File photo = photos.get(position);
            holder.imageView.setImageURI(Uri.fromFile(photo));

            boolean isSelected = selectedPhotos.contains(photo);
            holder.checkbox.setChecked(isSelected);
            holder.checkbox.setVisibility(isSelectionMode ? View.VISIBLE : View.GONE);
            holder.overlay.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            holder.cardView.setStrokeWidth(isSelected ? 4 : 0);

            holder.itemView.setOnClickListener(v -> {
                if (isSelectionMode) {
                    toggleSelection(photo);
                } else {
                    Intent intent = new Intent(GalleryActivity.this, PhotoPreviewActivity.class);
                    ArrayList<String> paths = new ArrayList<>();
                    for (File f : photoFiles) {
                        paths.add(f.getAbsolutePath());
                    }
                    intent.putStringArrayListExtra(PhotoPreviewActivity.EXTRA_PHOTO_LIST, paths);
                    intent.putExtra(PhotoPreviewActivity.EXTRA_START_INDEX, position);
                    startActivity(intent);
                }
            });

            holder.itemView.setOnLongClickListener(v -> {
                if (!isSelectionMode) {
                    isSelectionMode = true;
                    toggleSelection(photo);
                } else {
                    toggleSelection(photo);
                }
                return true;
            });
        }

        private void toggleSelection(File photo) {
            if (selectedPhotos.contains(photo)) {
                selectedPhotos.remove(photo);
                if (selectedPhotos.isEmpty()) {
                    exitSelectionMode();
                    return;
                }
            } else {
                selectedPhotos.add(photo);
            }
            notifyDataSetChanged();
            invalidateOptionsMenu();
        }

        @Override
        public int getItemCount() {
            return photos.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            ImageView imageView;
            CheckBox checkbox;
            MaterialCardView cardView;
            View overlay;

            ViewHolder(View itemView) {
                super(itemView);
                imageView = itemView.findViewById(R.id.imageView);
                checkbox = itemView.findViewById(R.id.selectionCheckbox);
                cardView = itemView.findViewById(R.id.cardView);
                overlay = itemView.findViewById(R.id.selectionOverlay);
            }
        }
    }
}
