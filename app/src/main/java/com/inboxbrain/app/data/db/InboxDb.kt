package com.inboxbrain.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        Conversation::class,
        Message::class,
        MessageFts::class,
        SelfName::class,
        TaskItem::class,
        SeenApp::class,
        ShopOffer::class,
        DraftReply::class,
        SaleIndex::class,
        BlockedSource::class,
    ],
    version = 7,
    exportSchema = false,
)
abstract class InboxDb : RoomDatabase() {
    abstract fun inboxDao(): InboxDao
}
