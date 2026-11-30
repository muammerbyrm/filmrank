package com.animeswipe.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.databinding.FragmentLibraryBinding;
import com.animeswipe.databinding.ItemLibraryEntryBinding;
import com.animeswipe.model.MediaType;
import com.animeswipe.model.WatchStatus;
import com.animeswipe.ui.viewmodel.LibraryViewModel;
import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

import dagger.hilt.android.AndroidEntryPoint;

/**
 * Kişisel kütüphane ekranı (MVVM + Hilt): İzlenecek / İzliyorum / İzledim + Anime/Film/Dizi
 * filtreleri, canlı arama, sıralama, bölüm takip çubuğu (+1), DetailSheet ve sola kaydırarak silme.
 */
@AndroidEntryPoint
public class LibraryFragment extends Fragment {
    private FragmentLibraryBinding binding;
    private AnimeSwipeApp app;
    private LibraryViewModel viewModel;
    private LibraryAdapter adapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentLibraryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (AnimeSwipeApp) requireActivity().getApplication();
        viewModel = new ViewModelProvider(this).get(LibraryViewModel.class);

        adapter = new LibraryAdapter();
        binding.rvLibrary.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvLibrary.setAdapter(adapter);

        viewModel.getItems().observe(getViewLifecycleOwner(), items -> {
            if (binding == null) return;
            adapter.setItems(items);
            binding.tvLibraryEmpty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        });

        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int pos = viewHolder.getBindingAdapterPosition();
                LibraryViewModel.LibraryItem removed = adapter.getItem(pos);
                if (removed != null) {
                    viewModel.removeEntry(removed.anime.getId());
                    Toast.makeText(requireContext(),
                            "Kütüphaneden çıkarıldı: " + removed.anime.getTitle(),
                            Toast.LENGTH_SHORT).show();
                }
            }
        }).attachToRecyclerView(binding.rvLibrary);

        binding.libraryFilterChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chipPlan) viewModel.setStatusFilter(WatchStatus.PLAN_TO_WATCH);
            else if (id == R.id.chipWatching) viewModel.setStatusFilter(WatchStatus.WATCHING);
            else if (id == R.id.chipCompleted) viewModel.setStatusFilter(WatchStatus.COMPLETED);
            else viewModel.setStatusFilter(null);
        });

        binding.libraryMediaChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chipMediaAnime) viewModel.setMediaTypeFilter(MediaType.ANIME);
            else if (id == R.id.chipMediaMovie) viewModel.setMediaTypeFilter(MediaType.MOVIE);
            else if (id == R.id.chipMediaSeries) viewModel.setMediaTypeFilter(MediaType.SERIES);
            else viewModel.setMediaTypeFilter(null);
        });

        binding.btnLibrarySort.setOnClickListener(v -> {
            LibraryViewModel.SortOrder next = viewModel.cycleSortOrder();
            binding.btnLibrarySort.setText(next.getLabel());
        });

        binding.etLibrarySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                viewModel.setSearchQuery(s == null ? "" : s.toString());
            }
        });

        viewModel.refresh();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden && viewModel != null) {
            viewModel.refresh();
        }
    }

    private void showEditDialog(LibraryViewModel.LibraryItem item) {
        String[] actions = {"Durumu: İzlenecek", "Durumu: İzliyorum", "Durumu: İzledim",
                "Puan ve Not Ekle", "Kütüphaneden Çıkar"};
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(item.anime.getTitle())
                .setItems(actions, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            viewModel.updateStatus(item.anime.getId(), WatchStatus.PLAN_TO_WATCH);
                            break;
                        case 1:
                            viewModel.updateStatus(item.anime.getId(), WatchStatus.WATCHING);
                            if (item.anime.getMediaType() != MediaType.MOVIE) {
                                int total = item.entry.getTotalEpisodes() > 0
                                        ? item.entry.getTotalEpisodes() : item.anime.getEpisodeCount();
                                int initialWatched = item.entry.getStatus() == WatchStatus.COMPLETED
                                        ? 0 : item.entry.getWatchedEpisodes();
                                showManualEpisodeDialog(item, initialWatched, total, true);
                            }
                            break;
                        case 2:
                            viewModel.updateStatus(item.anime.getId(), WatchStatus.COMPLETED);
                            break;
                        case 3:
                            showNoteRatingDialog(item);
                            break;
                        case 4:
                            viewModel.removeEntry(item.anime.getId());
                            break;
                    }
                })
                .show();
    }

    private void showNoteRatingDialog(LibraryViewModel.LibraryItem item) {
        LinearLayout layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 24, 48, 12);

        EditText etRating = new EditText(requireContext());
        etRating.setHint("Puanın (1-10)");
        if (item.entry.getUserRating() != null) {
            etRating.setText(String.valueOf(item.entry.getUserRating()));
        }

        EditText etNote = new EditText(requireContext());
        etNote.setHint("Kişisel notun...");
        etNote.setText(item.entry.getUserNote());

        layout.addView(etRating);
        layout.addView(etNote);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Not & Puan — " + item.anime.getTitle())
                .setView(layout)
                .setPositiveButton("Kaydet", (d, w) -> {
                    String ratingStr = etRating.getText().toString().trim();
                    String note = etNote.getText().toString().trim();
                    app.getIoExecutor().execute(() -> {
                        try {
                            if (!ratingStr.isEmpty()) {
                                int rating = Integer.parseInt(ratingStr);
                                app.getLibraryService().rate(app.getCurrentUser(), item.anime.getId(), rating);
                            }
                            app.getLibraryService().updateNote(app.getCurrentUser(), item.anime.getId(), note);
                            app.getUserRepository().save(app.getCurrentUser());
                            mainHandler.post(() -> viewModel.refresh());
                        } catch (IllegalArgumentException e) {
                            mainHandler.post(() -> Toast.makeText(requireContext(),
                                    "Puan 1 ile 10 arasında olmalı.", Toast.LENGTH_SHORT).show());
                        }
                    });
                })
                .setNegativeButton("İptal", null)
                .show();
    }

    private void showManualEpisodeDialog(LibraryViewModel.LibraryItem item, int currentWatched,
                                         int initialTotal, boolean isNewWatchingPrompt) {
        AtomicInteger liveTotal = new AtomicInteger(Math.max(0, initialTotal));
        EditText input = new EditText(requireContext());
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint(initialTotal > 0
                ? "Bölüm numarası (0 - " + initialTotal + ")"
                : "İzlenen bölüm sayısı (örn. 4)");
        if (currentWatched > 0) {
            input.setText(String.valueOf(currentWatched));
            input.selectAll();
        }
        input.setPadding(48, 24, 48, 16);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle((isNewWatchingPrompt ? "Kaçıncı Bölümdesin? — " : "Bölüm İlerlemesi — ")
                        + item.anime.getTitle())
                .setView(input)
                .setPositiveButton("Kaydet", (d, w) -> {
                    String raw = input.getText().toString().trim();
                    if (raw.isEmpty()) return;
                    try {
                        int val = Integer.parseInt(raw);
                        int cap = liveTotal.get();
                        if (cap > 0 && val > cap) val = cap;
                        if (val < 0) val = 0;
                        viewModel.setWatchedEpisodes(item.anime.getId(), val);
                    } catch (NumberFormatException ignored) {
                    }
                })
                .setNegativeButton(isNewWatchingPrompt ? "Şimdilik Geç" : "İptal", null);
        if (isNewWatchingPrompt) {
            builder.setMessage(initialTotal > 0
                    ? "İzliyorum listesine alındı. Kaldığın bölümü gir (Toplam " + initialTotal + " bölüm):"
                    : "İzliyorum listesine alındı. Kaldığın bölümü gir:");
        }
        AlertDialog dialog = builder.show();

        if (initialTotal <= 0) {
            app.getIoExecutor().execute(() -> {
                int resolved = app.getEpisodeCountResolver().resolveTotalEpisodes(item.anime);
                if (resolved > 0) {
                    liveTotal.set(resolved);
                    viewModel.syncTotalEpisodes(item.anime.getId(), resolved);
                    mainHandler.post(() -> {
                        if (isAdded() && dialog.isShowing()) {
                            input.setHint("Bölüm numarası (0 - " + resolved + ")");
                            if (isNewWatchingPrompt) {
                                dialog.setMessage("İzliyorum listesine alındı. Kaldığın bölümü gir (Toplam "
                                        + resolved + " bölüm):");
                            }
                        }
                    });
                }
            });
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private class LibraryAdapter extends RecyclerView.Adapter<LibraryAdapter.Holder> {
        private final List<LibraryViewModel.LibraryItem> data = new ArrayList<>();

        void setItems(List<LibraryViewModel.LibraryItem> items) {
            data.clear();
            if (items != null) data.addAll(items);
            notifyDataSetChanged();
        }

        LibraryViewModel.LibraryItem getItem(int position) {
            return (position >= 0 && position < data.size()) ? data.get(position) : null;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemLibraryEntryBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            LibraryViewModel.LibraryItem item = data.get(position);
            holder.binding.tvLibTitle.setText(item.anime.getTitle());
            String rating = item.entry.getUserRating() == null ? "-" : item.entry.getUserRating() + "/10";
            holder.binding.tvLibStatus.setText(item.anime.getMediaType().getDisplayName()
                    + "  •  " + item.entry.getStatus().getDisplayName()
                    + "  •  ★ " + String.format(Locale.US, "%.1f", item.anime.getScore())
                    + "  •  Puanım: " + rating);
            holder.binding.tvLibNote.setText(item.entry.getUserNote().isEmpty()
                    ? String.join(", ", item.anime.getGenres())
                    : "Not: " + item.entry.getUserNote());

            // Bölüm takip çubuğu (Dizi/Anime için — Filmlerde gösterilmez!)
            boolean showEpisodes = item.anime.getMediaType() != MediaType.MOVIE
                    && (item.entry.getStatus() == WatchStatus.WATCHING
                    || item.entry.getStatus() == WatchStatus.COMPLETED
                    || item.entry.getWatchedEpisodes() > 0
                    || item.anime.getEpisodeCount() > 0);
            if (showEpisodes) {
                boolean isCompleted = item.entry.getStatus() == WatchStatus.COMPLETED;
                int total = item.entry.getTotalEpisodes() > 0
                        ? item.entry.getTotalEpisodes() : item.anime.getEpisodeCount();
                int watched;
                if (isCompleted && total > 0) {
                    watched = total;
                } else if (total > 0) {
                    watched = Math.min(item.entry.getWatchedEpisodes(), total);
                } else {
                    watched = item.entry.getWatchedEpisodes();
                }
                boolean atMax = isCompleted || (total > 0 && watched >= total);

                holder.binding.episodeProgressRow.setVisibility(View.VISIBLE);
                int progressPct;
                if (isCompleted) {
                    progressPct = 100;
                } else if (total > 0) {
                    progressPct = Math.min(100, (int) Math.round((watched * 100.0) / total));
                } else {
                    progressPct = watched > 0 ? Math.min(85, watched * 8) : 0;
                }
                holder.binding.pbLibEpisode.setProgress(progressPct);
                if (total > 0) {
                    holder.binding.tvLibEpisodeProgress.setText(watched + " / " + total + " blm");
                } else if (isCompleted) {
                    holder.binding.tvLibEpisodeProgress.setText("Tamamlandı ✓");
                } else {
                    holder.binding.tvLibEpisodeProgress.setText(watched + " / ... blm");
                }

                holder.binding.btnLibEpisodeMinus.setEnabled(watched > 0);
                holder.binding.btnLibEpisodeMinus.setAlpha(watched > 0 ? 1.0f : 0.35f);
                holder.binding.btnLibEpisodeMinus.setOnClickListener(v -> {
                    if (watched > 0) {
                        viewModel.decrementEpisode(item.anime.getId());
                    }
                });

                holder.binding.btnLibEpisodePlus.setText(atMax ? "✓" : "+1");
                holder.binding.btnLibEpisodePlus.setEnabled(!atMax);
                holder.binding.btnLibEpisodePlus.setAlpha(atMax ? 0.45f : 1.0f);
                holder.binding.btnLibEpisodePlus.setOnClickListener(v -> {
                    if (!atMax) {
                        viewModel.incrementEpisode(item.anime.getId());
                    }
                });

                holder.binding.tvLibEpisodeProgress.setOnClickListener(v ->
                        showManualEpisodeDialog(item, watched, total, false));
            } else {
                holder.binding.episodeProgressRow.setVisibility(View.GONE);
            }

            Glide.with(holder.binding.ivLibPoster.getContext())
                    .load(item.anime.getPosterUrl())
                    .centerCrop()
                    .into(holder.binding.ivLibPoster);

            holder.binding.getRoot().setOnClickListener(v ->
                    DetailSheet.newInstance(item.anime.getId())
                            .show(getChildFragmentManager(), "lib_detail"));
            holder.binding.getRoot().setOnLongClickListener(v -> {
                showEditDialog(item);
                return true;
            });
            holder.binding.btnLibMore.setOnClickListener(v -> showEditDialog(item));
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final ItemLibraryEntryBinding binding;

            Holder(ItemLibraryEntryBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
