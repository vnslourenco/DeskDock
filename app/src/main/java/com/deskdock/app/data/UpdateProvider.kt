package com.deskdock.app.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Grants the system installer read access to exactly one verified APK. */
class UpdateProvider:ContentProvider(){
    override fun onCreate()=true
    private fun apk(uri:Uri):File{
        val c=context ?: throw FileNotFoundException()
        if(uri.authority!=c.packageName+".updates" || uri.path!="/update.apk" || uri.query!=null)throw FileNotFoundException()
        val file=File(c.cacheDir,"updates/update.apk")
        if(!file.isFile)throw FileNotFoundException()
        return file
    }
    override fun getType(uri:Uri):String{apk(uri);return "application/vnd.android.package-archive"}
    override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor{
        if(mode!="r")throw FileNotFoundException()
        return ParcelFileDescriptor.open(apk(uri),ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor{
        val file=apk(uri)
        val columns=(projection?.toList() ?: listOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)).filter{it==OpenableColumns.DISPLAY_NAME || it==OpenableColumns.SIZE}
        return MatrixCursor(columns.toTypedArray()).apply{
            addRow(columns.map{if(it==OpenableColumns.DISPLAY_NAME)file.name else file.length()}.toTypedArray())
        }
    }
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
