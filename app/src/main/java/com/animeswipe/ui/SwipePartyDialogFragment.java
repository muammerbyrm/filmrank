package com.animeswipe.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.animeswipe.AnimeSwipeApp;
import com.animeswipe.databinding.DialogSwipePartyBinding;
import com.animeswipe.model.Anime;
import com.animeswipe.party.SwipePartyEngine;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.io.IOException;
import java.util.List;

/**
 * Gerçek zamanlı Swipe Party odası kurma ve katılma arayüzü.
 */
public class SwipePartyDialogFragment extends BottomSheetDialogFragment {

    public interface OnPartyReadyListener {
        void onPartyDeckReady(List<Anime> deck);
    }

    private DialogSwipePartyBinding binding;
    private AnimeSwipeApp app;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private OnPartyReadyListener readyListener;

    private final SwipePartyEngine.Listener engineListener = new SwipePartyEngine.Listener() {
        @Override
        public void onStatusChanged(String statusMessage, int peerCount) {
            mainHandler.post(() -> {
                if (binding != null) {
                    binding.tvPartyStatus.setText("Durum: " + statusMessage);
                }
            });
        }

        @Override
        public void onDeckSynchronized(List<Anime> syncedDeck) {
            mainHandler.post(() -> {
                if (readyListener != null) {
                    readyListener.onPartyDeckReady(syncedDeck);
                }
                Toast.makeText(requireContext(),
                        "🎉 Canlı deste senkronize edildi (" + syncedDeck.size() + " kart)!",
                        Toast.LENGTH_SHORT).show();
                dismissAllowingStateLoss();
            });
        }
    };

    public void setOnPartyReadyListener(OnPartyReadyListener listener) {
        this.readyListener = listener;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = DialogSwipePartyBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (AnimeSwipeApp) requireActivity().getApplication();
        SwipePartyEngine engine = app.getSwipePartyEngine();
        engine.addListener(engineListener);

        if (engine.isActive()) {
            binding.tvPartyStatus.setText("Aktif Oda (" + engine.getRole() + " • " + engine.getParticipantCount() + " kişi)");
            if (!engine.getRoomCode().isEmpty()) {
                binding.tvPartyCode.setText("📋 " + engine.getRoomCode() + " (Kopyalamak için dokun)");
                binding.tvPartyCode.setVisibility(View.VISIBLE);
            }
            binding.btnPartyLeave.setVisibility(View.VISIBLE);
        }

        binding.tvPartyCode.setOnClickListener(v -> {
            String code = engine.getRoomCode();
            if (code.isEmpty()) return;
            ClipboardManager cm = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Swipe Party Kodu", code));
                Toast.makeText(requireContext(), "Oda kodu kopyalandı!", Toast.LENGTH_SHORT).show();
            }
        });

        binding.btnPartyHost.setOnClickListener(v -> {
            binding.btnPartyHost.setEnabled(false);
            app.getIoExecutor().execute(() -> {
                try {
                    app.ensureInitialDataLoaded(app.getActiveMediaType());
                    List<Anime> deck = app.getFeedService().nextBatch(
                            app.getCurrentUser(), 20, null, null);
                    String code = engine.startHostRoom(app.getCurrentUser().getName(), deck);
                    mainHandler.post(() -> {
                        if (binding == null) return;
                        binding.btnPartyHost.setEnabled(true);
                        binding.tvPartyCode.setText("📋 " + code + " (Kopyalamak için dokun)");
                        binding.tvPartyCode.setVisibility(View.VISIBLE);
                        binding.btnPartyLeave.setVisibility(View.VISIBLE);
                        if (readyListener != null && !deck.isEmpty()) {
                            readyListener.onPartyDeckReady(deck);
                        }
                    });
                } catch (IOException | RuntimeException e) {
                    mainHandler.post(() -> {
                        if (binding == null) return;
                        binding.btnPartyHost.setEnabled(true);
                        Toast.makeText(requireContext(), "Oda kurulamadı: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        binding.btnPartyJoin.setOnClickListener(v -> {
            String code = binding.etPartyJoinCode.getText().toString().trim();
            if (code.isEmpty()) {
                Toast.makeText(requireContext(), "Lütfen oda kodunu yapıştır.", Toast.LENGTH_SHORT).show();
                return;
            }
            binding.btnPartyJoin.setEnabled(false);
            app.getIoExecutor().execute(() -> {
                try {
                    engine.joinRoom(app.getCurrentUser().getName(), code);
                    mainHandler.post(() -> {
                        if (binding != null) {
                            binding.btnPartyJoin.setEnabled(true);
                            binding.btnPartyLeave.setVisibility(View.VISIBLE);
                        }
                    });
                } catch (IOException | RuntimeException e) {
                    mainHandler.post(() -> {
                        if (binding == null) return;
                        binding.btnPartyJoin.setEnabled(true);
                        Toast.makeText(requireContext(), "Bağlantı hatası: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        });

        binding.btnPartyLeave.setOnClickListener(v -> {
            engine.leaveRoom();
            Toast.makeText(requireContext(), "Swipe Party odasından ayrıldın.", Toast.LENGTH_SHORT).show();
            dismissAllowingStateLoss();
        });
    }

    @Override
    public void onDestroyView() {
        if (app != null) {
            app.getSwipePartyEngine().removeListener(engineListener);
        }
        super.onDestroyView();
        binding = null;
    }
}
