package com.iopsdesk.module.order.service.impl;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 classpath 中的中文字体能被 PDFBox 3 的 PDType0Font 正确加载并输出中文。
 */
class PdfFontTest {

    @Test
    void loadsChineseFontFromClasspath() throws Exception {
        try (InputStream in = new ClassPathResource("fonts/WenQuanYiMicroHei.ttf").getInputStream();
             PDDocument document = new PDDocument()) {
            PDFont font = PDType0Font.load(document, in);
            assertNotNull(font);

            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(font, 12f);
                content.newLineAtOffset(50f, 700f);
                content.showText("订单管理 - 中文测试");
                content.endText();
            }
            assertTrue(document.getNumberOfPages() > 0);
        }
    }
}
