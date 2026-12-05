package com.bracu.studenthub

import android.app.Application
import com.bracu.studenthub.data.Api
import com.bracu.studenthub.data.Repository
import com.bracu.studenthub.data.TokenStore

/** Poor man's dependency container: one token store and one repository for the whole app. */
class StudentHubApp : Application() {
    lateinit var tokenStore: TokenStore
        private set
    lateinit var repo: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        ThemePrefs.apply(this)
        tokenStore = TokenStore(this)
        repo = Repository(Api.create(tokenStore), tokenStore)
    }
}
