package com.lin0721.linmusic.desktop.ui.components

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File

private var clipboardCopyObserver: ((String) -> Unit)? = null

fun registerClipboardCopyObserver(observer: ((String) -> Unit)?) {
    clipboardCopyObserver = observer
}

fun copyTextToClipboard(text: String): Boolean = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}.onSuccess {
    clipboardCopyObserver?.invoke(text)
}.isSuccess

// 放入文件本身，可直接粘贴到聊天窗口或文件管理器
fun copyFileToClipboard(file: File): Boolean = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(FileTransferable(file.absoluteFile), null)
}.isSuccess

internal class FileTransferable(private val file: File) : Transferable {
    override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.javaFileListFlavor)

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.javaFileListFlavor

    override fun getTransferData(flavor: DataFlavor): Any =
        if (isDataFlavorSupported(flavor)) listOf(file) else throw UnsupportedFlavorException(flavor)
}

// 复制歌曲信息的统一格式：歌名 - 歌手
fun songInfoText(name: String, artists: String): String =
    if (artists.isBlank()) name else "$name - $artists"

// 网易云单曲页链接
fun songLink(songId: Long): String = "https://music.163.com/song?id=$songId"

// 读取系统剪贴板文本，无文本或读取失败返回空串
fun readTextFromClipboard(): String = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull().orEmpty()
