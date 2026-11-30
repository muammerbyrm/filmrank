package com.animeswipe.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.R;
import com.animeswipe.data.NewReleasesRepository;
import com.animeswipe.databinding.FragmentNewReleasesBinding;
import com.animeswipe.databinding.ItemReleaseEntryBinding;
import com.animeswipe.model.Anime;
import com.animeswipe.model.MediaType;
import com.animeswipe.ui.viewmodel.NewReleasesViewModel;
import com.bumptech.glide.Glide;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dagger.hilt.android.AndroidEntryPoint;

/**
 * "Yeniler" sekmesi: yeni çıkmaya başlayan, devam sezonu gelen veya yakında çıkacak
 * Anime, Film ve Dizileri canlı listeler.
 */
@AndroidEntryPoint
public class NewReleasesFragment extends Fragment {
    private FragmentNewReleasesBinding binding;
    private AnimeSwipeApp app;
    private NewReleasesViewModel viewModel;
    private ReleasesAdapter adapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentNewReleasesBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (AnimeSwipeApp) requireActivity().getApplication();
        viewModel = new ViewModelProvider(this).get(NewReleasesViewModel.class);

        adapter = new ReleasesAdapter();
        binding.rvReleases.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvReleases.setAdapter(adapter);

        viewModel.getItems().observe(getViewLifecycleOwner(), items -> {
            if (binding == null) return;
            adapter.setItems(items);
            boolean isLoading = Boolean.TRUE.equals(viewModel.isLoading().getValue());
            binding.tvReleasesEmpty.setVisibility(!isLoading && items.isEmpty() ? View.VISIBLE : View.GONE);
        });

        viewModel.isLoading().observe(getViewLifecycleOwner(), isLoading -> {
            if (binding == null) return;
            boolean loading = Boolean.TRUE.equals(isLoading);
            binding.pbReleasesLoading.setVisibility(loading && adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
            if (!loading) {
                binding.tvReleasesEmpty.setVisibility(adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
            }
        });

        binding.releaseMediaChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chipRelMediaAnime) viewModel.setMediaTypeFilter(MediaType.ANIME);
            else if (id == R.id.chipRelMediaMovie) viewModel.setMediaTypeFilter(MediaType.MOVIE);
            else if (id == R.id.chipRelMediaSeries) viewModel.setMediaTypeFilter(MediaType.SERIES);
            else viewModel.setMediaTypeFilter(null);
        });

        binding.releaseCategoryChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int id = checkedIds.get(0);
            if (id == R.id.chipRelCatAiring) {
                viewModel.setBucketFilter(NewReleasesViewModel.FilterBucket.AIRING_AND_NEW);
            } else if (id == R.id.chipRelCatSeason) {
                viewModel.setBucketFilter(NewReleasesViewModel.FilterBucket.NEW_SEASON);
            } else if (id == R.id.chipRelCatUpcoming) {
                viewModel.setBucketFilter(NewReleasesViewModel.FilterBucket.UPCOMING);
            } else {
                viewModel.setBucketFilter(NewReleasesViewModel.FilterBucket.ALL);
            }
        });

        binding.btnRefreshReleases.setOnClickListener(v -> viewModel.load(true));
        viewModel.load(false);
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden && adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private class ReleasesAdapter extends RecyclerView.Adapter<ReleasesAdapter.Holder> {
        private final List<NewReleasesRepository.ReleaseItem> data = new ArrayList<>();

        void setItems(List<NewReleasesRepository.ReleaseItem> items) {
            data.clear();
            if (items != null) data.addAll(items);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(ItemReleaseEntryBinding.inflate(
                    LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            NewReleasesRepository.ReleaseItem item = data.get(position);
            Anime anime = item.getAnime();

            holder.binding.tvRelTitle.setText(anime.getTitle());
            holder.binding.tvRelBadge.setText(item.getStatusBadge());

            int badgeColorRes;
            switch (item.getCategory()) {
                case AIRING_NOW:
                    badgeColorRes = R.color.accent_green;
                    break;
                case NEW_SEASON:
                    badgeColorRes = R.color.accent_cyan;
                    break;
                case UPCOMING:
                    badgeColorRes = R.color.accent_amber;
                    break;
                default:
                    badgeColorRes = R.color.accent_primary;
                    break;
            }
            holder.binding.tvRelBadge.setTextColor(
                    ContextCompat.getColor(holder.binding.tvRelBadge.getContext(), badgeColorRes));

            String scorePart = anime.getScore() > 0.0
                    ? "  •  ★ " + String.format(Locale.US, "%.1f", anime.getScore()) : "";
            String datePart = !item.getReleaseDateText().isEmpty()
                    ? "  •  " + item.getReleaseDateText() : "";
            holder.binding.tvRelMeta.setText(anime.getMediaType().getDisplayName() + scorePart + datePart);

            String genres = anime.getGenres().isEmpty() ? anime.getStudio() : String.join(", ", anime.getGenres());
            holder.binding.tvRelGenres.setText(genres);

            boolean inLibrary = app.getCurrentUser().getLibraryEntry(anime.getId()).isPresent();
            holder.binding.btnRelBookmark.setText(inLibrary ? "✓ Kütüphanede" : "+ İzlenecek");
            holder.binding.btnRelBookmark.setTextColor(ContextCompat.getColor(
                    holder.binding.btnRelBookmark.getContext(),
                    inLibrary ? R.color.accent_green : R.color.text_primary));
            holder.binding.btnRelBookmark.setOnClickListener(v -> {
                if (app.getCurrentUser().getLibraryEntry(anime.getId()).isPresent()) {
                    Toast.makeText(requireContext(), "Zaten kütüphanende kayıtlı.", Toast.LENGTH_SHORT).show();
                    return;
                }
                viewModel.quickAddToPlan(anime, () -> mainHandler.post(() -> {
                    if (!isAdded()) return;
                    Toast.makeText(requireContext(),
                            "İzlenecek listesine eklendi: " + anime.getTitle(),
                            Toast.LENGTH_SHORT).show();
                    notifyDataSetChanged();
                }));
            });

            Glide.with(holder.binding.ivRelPoster.getContext())
                    .load(anime.getPosterUrl())
                    .centerCrop()
                    .into(holder.binding.ivRelPoster);

            holder.binding.getRoot().setOnClickListener(v ->
                    DetailSheet.newInstance(anime.getId())
                            .show(getChildFragmentManager(), "rel_detail"));
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        class Holder extends RecyclerView.ViewHolder {
            final ItemReleaseEntryBinding binding;

            Holder(ItemReleaseEntryBinding binding) {
                super(binding.getRoot());
                this.binding = binding;
            }
        }
    }
}
