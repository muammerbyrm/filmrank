package com.animeswipe;

import androidx.test.espresso.Espresso;
import androidx.test.espresso.action.ViewActions;
import androidx.test.espresso.assertion.ViewAssertions;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.animeswipe.ui.MainActivity;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Google Play üretim kalitesi Espresso UI enstrümantasyon testleri:
 * alt gezinme sekmeleri, kütüphane arama alanı ve profil/ayarlar geçişlerini doğrular.
 */
@RunWith(AndroidJUnit4.class)
public class MainUiEspressoTest {

    @Rule
    public ActivityScenarioRule<MainActivity> activityRule =
            new ActivityScenarioRule<>(MainActivity.class);

    @Test
    public void bottomNavigationSwitchesBetweenFeedLibraryAndStats() {
        Espresso.onView(ViewMatchers.withId(R.id.bottomNavigation))
                .check(ViewAssertions.matches(ViewMatchers.isDisplayed()));

        Espresso.onView(ViewMatchers.withId(R.id.nav_releases))
                .perform(ViewActions.click());
        Espresso.onView(ViewMatchers.withId(R.id.releaseMediaChips))
                .check(ViewAssertions.matches(ViewMatchers.isDisplayed()));

        Espresso.onView(ViewMatchers.withId(R.id.nav_library))
                .perform(ViewActions.click());
        Espresso.onView(ViewMatchers.withId(R.id.etLibrarySearch))
                .check(ViewAssertions.matches(ViewMatchers.isDisplayed()));

        Espresso.onView(ViewMatchers.withId(R.id.nav_stats))
                .perform(ViewActions.click());
        Espresso.onView(ViewMatchers.withId(R.id.trailerLanguageChips))
                .check(ViewAssertions.matches(ViewMatchers.isDisplayed()));

        Espresso.onView(ViewMatchers.withId(R.id.nav_feed))
                .perform(ViewActions.click());
        Espresso.onView(ViewMatchers.withId(R.id.btnTranslateToggle))
                .check(ViewAssertions.matches(ViewMatchers.isDisplayed()));
    }
}
