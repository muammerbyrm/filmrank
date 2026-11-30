package com.animeswipe.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentTransaction;

import com.animeswipe.R;
import com.animeswipe.databinding.ActivityMainBinding;

import dagger.hilt.android.AndroidEntryPoint;

/**
 * Ana ekran: Tam boy (edge-to-edge) Reels kart akışı, Kütüphane ve Profil/İstatistik sekmeleri.
 * Sekme geçişlerinde {@code hide/show} kullanarak ön-tamponlu video oynatıcıları korur.
 */
@AndroidEntryPoint
public class MainActivity extends AppCompatActivity {
    private static final String TAG_FEED = "tab_feed";
    private static final String TAG_RELEASES = "tab_releases";
    private static final String TAG_LIBRARY = "tab_library";
    private static final String TAG_STATS = "tab_stats";

    private ActivityMainBinding binding;
    private FeedFragment feedFragment;
    private NewReleasesFragment releasesFragment;
    private LibraryFragment libraryFragment;
    private StatsFragment statsFragment;
    private Fragment activeFragment;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Tam ekran (edge-to-edge): üstteki durum çubuğu şeffaf olur, video/poster en tepeye uzanır
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.bottomNavigation, (v, insets) -> {
            Insets navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), navBars.bottom);
            return insets;
        });

        if (savedInstanceState != null) {
            feedFragment = (FeedFragment) getSupportFragmentManager().findFragmentByTag(TAG_FEED);
            releasesFragment = (NewReleasesFragment) getSupportFragmentManager().findFragmentByTag(TAG_RELEASES);
            libraryFragment = (LibraryFragment) getSupportFragmentManager().findFragmentByTag(TAG_LIBRARY);
            statsFragment = (StatsFragment) getSupportFragmentManager().findFragmentByTag(TAG_STATS);
            if (feedFragment != null && !feedFragment.isHidden()) activeFragment = feedFragment;
            else if (releasesFragment != null && !releasesFragment.isHidden()) activeFragment = releasesFragment;
            else if (libraryFragment != null && !libraryFragment.isHidden()) activeFragment = libraryFragment;
            else if (statsFragment != null && !statsFragment.isHidden()) activeFragment = statsFragment;
        }

        if (activeFragment == null) {
            if (feedFragment == null) {
                feedFragment = new FeedFragment();
                getSupportFragmentManager().beginTransaction()
                        .add(R.id.fragmentContainer, feedFragment, TAG_FEED)
                        .commit();
            } else {
                getSupportFragmentManager().beginTransaction()
                        .show(feedFragment)
                        .commit();
            }
            activeFragment = feedFragment;
        }

        binding.bottomNavigation.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_feed) {
                if (feedFragment == null) feedFragment = new FeedFragment();
                switchTab(feedFragment, TAG_FEED);
                return true;
            } else if (id == R.id.nav_releases) {
                if (releasesFragment == null) releasesFragment = new NewReleasesFragment();
                switchTab(releasesFragment, TAG_RELEASES);
                return true;
            } else if (id == R.id.nav_library) {
                if (libraryFragment == null) libraryFragment = new LibraryFragment();
                switchTab(libraryFragment, TAG_LIBRARY);
                return true;
            } else if (id == R.id.nav_stats) {
                if (statsFragment == null) statsFragment = new StatsFragment();
                switchTab(statsFragment, TAG_STATS);
                return true;
            }
            return false;
        });
    }

    public void openFeedTab() {
        binding.bottomNavigation.setSelectedItemId(R.id.nav_feed);
    }

    private void switchTab(Fragment target, String tag) {
        if (target == activeFragment) {
            return;
        }
        FragmentTransaction tx = getSupportFragmentManager().beginTransaction();
        if (activeFragment != null) {
            tx.hide(activeFragment);
        }
        if (target.isAdded()) {
            tx.show(target);
        } else {
            tx.add(R.id.fragmentContainer, target, tag);
        }
        tx.commit();
        activeFragment = target;
    }
}
