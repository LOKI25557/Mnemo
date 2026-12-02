package com.mnemo.intelligence.tools

import com.mnemo.core.model.DataSourceType
import com.mnemo.core.model.MemoryItem
import com.mnemo.core.model.connector.FilesConnector
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindFilesToolTest {

    private val fakeConnector = object : FilesConnector {
        override suspend fun hasPermission(): Boolean = true
        override suspend fun searchFiles(query: String, extensions: List<String>?): List<MemoryItem> {
            return if (extensions?.contains("pdf") == true || query.contains("invoice")) {
                listOf(
                    MemoryItem(
                        id = "file_1",
                        sourceType = DataSourceType.FILE,
                        title = "invoice_nov.pdf",
                        content = "Document: invoice_nov.pdf | Size: 120 KB",
                        sourceUri = "file:///storage/emulated/0/Download/invoice_nov.pdf"
                    )
                )
            } else emptyList()
        }
    }

    @Test
    fun testFindFilesSuccess() = runTest {
        val tool = FindFilesTool(fakeConnector)
        val result = tool.execute(mapOf("extension" to "pdf"))

        assertTrue(result.isSuccess)
        assertEquals(1, result.sources.size)
        assertEquals("invoice_nov.pdf", result.sources.first().title)
        assertTrue(result.message.contains("invoice_nov.pdf"))
    }

    @Test
    fun testFindFilesEmpty() = runTest {
        val tool = FindFilesTool(fakeConnector)
        val result = tool.execute(mapOf("query" to "nonexistent_file_xyz"))

        assertTrue(result.isSuccess)
        assertTrue(result.sources.isEmpty())
        assertTrue(result.message.contains("No local"))
    }

    @Test
    fun testMultiWordQueryMatchesSimilarDocuments() = runTest {
        val multiTokenConnector = object : FilesConnector {
            override suspend fun hasPermission(): Boolean = true
            override suspend fun searchFiles(query: String, extensions: List<String>?): List<MemoryItem> {
                return listOf(
                    MemoryItem(
                        id = "file_p1",
                        sourceType = DataSourceType.FILE,
                        title = "Mnemo_Project_Report.pdf",
                        content = "Document: Mnemo_Project_Report.pdf | Size: 210 KB",
                        sourceUri = "file:///storage/emulated/0/Download/Mnemo_Project_Report.pdf"
                    ),
                    MemoryItem(
                        id = "file_p2",
                        sourceType = DataSourceType.FILE,
                        title = "College_Projects.txt",
                        content = "Document: College_Projects.txt | Size: 12 KB",
                        sourceUri = "file:///storage/emulated/0/Documents/College_Projects.txt"
                    )
                )
            }
        }
        val tool = FindFilesTool(multiTokenConnector)
        val result = tool.execute(mapOf("query" to "Find my project document"))

        assertTrue(result.isSuccess)
        assertEquals(2, result.sources.size)
        assertTrue(result.message.contains("Mnemo_Project_Report.pdf"))
        assertTrue(result.message.contains("College_Projects.txt"))
    }
}
