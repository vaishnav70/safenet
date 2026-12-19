package com.vaishnav.safenet

import android.app.Application
import com.vaishnav.safenet.data.LocalStore
import com.vaishnav.safenet.data.SessionStore
import com.vaishnav.safenet.data.SupabaseClient

class SafeNetApp : Application() {
    lateinit var sessionStore: SessionStore
    lateinit var localStore: LocalStore
    lateinit var supabase: SupabaseClient

    override fun onCreate() {
        super.onCreate()
        sessionStore = SessionStore(this)
        localStore = LocalStore(this)
        supabase = SupabaseClient(sessionStore)
    }
}
