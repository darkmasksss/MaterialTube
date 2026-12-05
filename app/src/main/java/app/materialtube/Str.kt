package app.materialtube

import android.content.Context

lateinit var appContext: Context

fun str(id: Int, vararg a: Any): String = appContext.getString(id, *a)
