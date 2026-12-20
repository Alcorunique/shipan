package cn.shipan.app;

import androidx.annotation.NonNull;
import androidx.room.*;
import java.util.List;

@Database(entities={Ledger.Record.class}, version=1, exportSchema=false)
public abstract class Ledger extends RoomDatabase {
    public abstract Records records();

    @Entity(tableName="ledger", primaryKeys={"book","stamp"})
    public static class Record {
        public int book;
        @NonNull public String stamp;
        @NonNull public String body;
        public Record(int book, @NonNull String stamp, @NonNull String body) {
            this.book=book;
            this.stamp=stamp;
            this.body=body;
        }
    }

    @Dao public interface Records {
        @Query("SELECT * FROM ledger WHERE book=:book ORDER BY stamp")
        List<Record> read(int book);
        @Insert(onConflict=OnConflictStrategy.REPLACE)
        void put(List<Record> records);
        @Query("DELETE FROM ledger WHERE book=:book")
        void clear(int book);
    }
}
