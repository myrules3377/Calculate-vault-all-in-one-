package com.calculatorvault.vip

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

private val ViewerGold = Color(0xFFFFD700)
private val ViewerCard = Color(0xFF111119)
private val ViewerMuted = Color(0xFF9A9AA8)

private val editableTextExtensions = setOf("txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "log", "rtf")

@Composable
internal fun VaultDocumentViewer(file: File, onClose: () -> Unit, onSave: (File) -> Boolean, onMessage: (String) -> Unit) {
    val extension = file.extension.lowercase()
    var text by remember(file.absolutePath) { mutableStateOf("") }
    var loading by remember(file.absolutePath) { mutableStateOf(true) }
    var changed by remember(file.absolutePath) { mutableStateOf(false) }
    var saving by remember(file.absolutePath) { mutableStateOf(false) }
    var findText by remember(file.absolutePath) { mutableStateOf("") }
    var replaceText by remember(file.absolutePath) { mutableStateOf("") }
    var docxPreview by remember(file.absolutePath) { mutableStateOf("") }
    var error by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        if (extension in editableTextExtensions) {
            text = withContext(Dispatchers.IO) { runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("") }
            loading = false
        } else if (extension == "docx") {
            docxPreview = withContext(Dispatchers.IO) { runCatching { readDocxText(file) }.getOrDefault("") }
            loading = false
            if (docxPreview.isBlank()) error = "Word document text could not be read."
        } else {
            loading = false
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF050508)).padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("VIP FAST VIEWER", color = ViewerGold, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                    Text(file.name.substringAfter('_', file.name), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                TextButton(onClick = onClose) { Text("CLOSE", color = ViewerGold) }
            }
            Spacer(Modifier.height(8.dp))
            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ViewerGold) }
                extension == "pdf" -> PdfViewer(file)
                extension in editableTextExtensions -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { text = text.replace(findText, replaceText); changed = true }, enabled = findText.isNotEmpty()) { Text("REPLACE", color = ViewerGold) }
                        TextButton(onClick = { findText = ""; replaceText = "" }) { Text("CLEAR", color = ViewerMuted) }
                    }
                    OutlinedTextField(value = findText, onValueChange = { findText = it }, label = { Text("Find word") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = replaceText, onValueChange = { replaceText = it }, label = { Text("Replace with") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.weight(1f).fillMaxWidth().background(ViewerCard, RoundedCornerShape(14.dp)).padding(12.dp)) {
                        BasicTextField(value = text, onValueChange = { text = it; changed = true }, modifier = Modifier.fillMaxSize(), textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 13.sp, lineHeight = 19.sp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { changed = false; onClose() }, modifier = Modifier.weight(1f)) { Text("CANCEL") }
                        Button(onClick = {
                            saving = true
                        }, enabled = changed && !saving, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = ViewerGold, contentColor = Color.Black)) { Text(if (saving) "SAVING..." else "SAVE CHANGES") }
                    }
                    LaunchedEffect(saving) {
                        if (saving) {
                            val ok = withContext(Dispatchers.IO) { runCatching { file.writeText(text, Charsets.UTF_8); onSave(file) }.getOrDefault(false) }
                            saving = false
                            if (ok) { changed = false; onMessage("Changes saved in the vault file.") } else error = "Could not save this file."
                        }
                    }
                }
                extension == "docx" -> {
                    Text("WORD DOCUMENT • EDIT TEXT", color = ViewerGold, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("Find and replace works on text runs in this DOCX file. Keep a backup before major formatting edits.", color = ViewerMuted, fontSize = 10.sp)
                    OutlinedTextField(value = findText, onValueChange = { findText = it }, label = { Text("Find word or phrase") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = replaceText, onValueChange = { replaceText = it }, label = { Text("Replace with") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.weight(1f).fillMaxWidth().background(ViewerCard, RoundedCornerShape(14.dp)).padding(12.dp)) {
                        Text(docxPreview, color = Color.White, fontSize = 12.sp, lineHeight = 18.sp)
                    }
                    Button(onClick = { saving = true }, enabled = findText.isNotEmpty() && !saving, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = ViewerGold, contentColor = Color.Black)) { Text(if (saving) "SAVING..." else "REPLACE AND SAVE WORD FILE") }
                    LaunchedEffect(saving) {
                        if (saving) {
                            val result = withContext(Dispatchers.IO) { runCatching { replaceDocxText(file, findText, replaceText) }.getOrDefault(0) }
                            saving = false
                            if (result > 0 && onSave(file)) {
                                docxPreview = withContext(Dispatchers.IO) { readDocxText(file) }
                                findText = ""
                                onMessage("$result matching text part(s) updated in the Word file.")
                            } else error = "No matching text was found, or the edited Word file could not be saved to the vault."
                        }
                    }
                }
                else -> {
                    Column(Modifier.fillMaxWidth().weight(1f).background(ViewerCard, RoundedCornerShape(16.dp)).padding(18.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("IN-APP VIEWER", color = ViewerGold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text("This format does not yet have a built-in viewer or editor. Your file remains safely stored in the vault and has not been sent to another app.", color = Color.White, fontSize = 12.sp)
                    }
                }
            }
            error?.let { Text(it, color = Color(0xFFFF7777), fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
    }
}

@Composable
private fun PdfViewer(file: File) {
    var pageCount by remember(file.absolutePath) { mutableIntStateOf(0) }
    LaunchedEffect(file.absolutePath) {
        pageCount = withContext(Dispatchers.IO) {
            runCatching { PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount } }.getOrDefault(0)
        }
    }
    if (pageCount <= 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("PDF could not be opened.", color = Color.White) }
    } else {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items((0 until pageCount).toList()) { index ->
                var bitmap by remember(file.absolutePath, index) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(file.absolutePath, index) {
                    bitmap = withContext(Dispatchers.IO) {
                        runCatching {
                            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                            PdfRenderer(descriptor).use { renderer ->
                                renderer.openPage(index).use { page ->
                                    val width = 1100
                                    val height = (width.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                                    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { target ->
                                        page.render(target, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    }
                                }
                            }
                        }.getOrNull()
                    }
                }
                Column(Modifier.fillMaxWidth().background(ViewerCard, RoundedCornerShape(10.dp)).padding(6.dp)) {
                    Text("PAGE ${index + 1} / $pageCount", color = ViewerGold, fontSize = 9.sp)
                    bitmap?.let { Image(it.asImageBitmap(), contentDescription = "PDF page ${index + 1}", modifier = Modifier.fillMaxWidth()) }
                        ?: Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = ViewerGold) }
                }
            }
        }
    }
}

private fun secureDocxXmlFactory(): DocumentBuilderFactory =
    DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        isXIncludeAware = false
        isExpandEntityReferences = false
    }

private fun readDocxText(file: File): String {
    ZipFile(file).use { zip ->
        val entry = zip.getEntry("word/document.xml") ?: return ""
        val document = zip.getInputStream(entry).use { secureDocxXmlFactory().newDocumentBuilder().parse(it) }
        val paragraphs = document.getElementsByTagNameNS("*", "p")
        return (0 until paragraphs.length).map { i ->
            val paragraph = paragraphs.item(i)
            val texts = paragraph.childNodes
            val builder = StringBuilder()
            fun walk(node: org.w3c.dom.Node) {
                if (node.nodeType == org.w3c.dom.Node.ELEMENT_NODE && node.localName == "t") builder.append(node.textContent)
                else for (j in 0 until node.childNodes.length) walk(node.childNodes.item(j))
            }
            walk(paragraph)
            builder.toString()
        }.filter { it.isNotBlank() }.joinToString("\n\n")
    }
}

private fun replaceDocxText(file: File, find: String, replacement: String): Int {
    if (find.isEmpty()) return 0
    val temp = File(file.parentFile, file.name + ".editing")
    var replacements = 0
    try {
        ZipFile(file).use { zip ->
            ZipOutputStream(FileOutputStream(temp)).use { output ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val copy = ZipEntry(entry.name)
                    output.putNextEntry(copy)
                    if (entry.name == "word/document.xml") {
                        val document = zip.getInputStream(entry).use { secureDocxXmlFactory().newDocumentBuilder().parse(it) }
                        val nodes = document.getElementsByTagNameNS("*", "t")
                        for (i in 0 until nodes.length) {
                            val node = nodes.item(i)
                            val before = node.textContent
                            val after = before.replace(find, replacement)
                            if (after != before) { replacements += before.windowed(find.length).count { it == find }; node.textContent = after }
                        }
                        val transformer = TransformerFactory.newInstance().newTransformer().apply { setOutputProperty(OutputKeys.ENCODING, "UTF-8"); setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no") }
                        transformer.transform(DOMSource(document), StreamResult(output))
                    } else zip.getInputStream(entry).use { it.copyTo(output) }
                    output.closeEntry()
                }
            }
        }
        if (replacements > 0 && temp.length() > 0L) {
            if (!temp.renameTo(file)) { file.delete(); if (!temp.renameTo(file)) return 0 }
        }
        return replacements
    } catch (_: Exception) {
        temp.delete()
        return 0
    }
}
