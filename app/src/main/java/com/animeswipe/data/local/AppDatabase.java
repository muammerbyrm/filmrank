package com.animeswipe.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Uygulamanın yerel SQLite (Room) veritabanı.
 * Şema sürümlemesi ve veri kayıpsız göç (v1 -> v2 -> v3) ile yönetilir; yıkıcı sıfırlama kullanılmaz.
 */
@Database(entities = {AnimeEntity.class}, version = 3, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {
    private static volatile AppDatabase instance;

    /** v1 -> v2: mediaType sütununu mevcut önbelleği koruyarak ekler. */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE animes ADD COLUMN mediaType TEXT DEFAULT 'ANIME'");
        }
    };

    /** v2 -> v3: TMDB eşleşmesi için imdbId ve kısa film bağlamı için durationMinutes ekler. */
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE animes ADD COLUMN imdbId TEXT NOT NULL DEFAULT ''");
            db.execSQL("ALTER TABLE animes ADD COLUMN durationMinutes INTEGER NOT NULL DEFAULT 0");
        }
    };

    public abstract AnimeDao animeDao();

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    instance = Room.databaseBuilder(
                            context.getApplicationContext(),
                            AppDatabase.class,
                            "animeswipe.db"
                    ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build();
                }
            }
        }
        return instance;
    }
}
