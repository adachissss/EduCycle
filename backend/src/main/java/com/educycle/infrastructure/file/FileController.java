package com.educycle.infrastructure.file;

import com.educycle.infrastructure.file.dto.FileUploadResponse;
import com.educycle.infrastructure.web.CurrentUser;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;

/** 文件接口（01 §2.1）。 */
@RestController
@RequestMapping("/api/v1/files")
public class FileController {

    private final FileService fileService;

    public FileController(FileService fileService) {
        this.fileService = fileService;
    }

    /** POST /api/v1/files — 上传（multipart：file + purpose）。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FileUploadResponse upload(@RequestParam("file") MultipartFile file,
                                     @RequestParam("purpose") String purpose) {
        CurrentUser user = CurrentUser.require();
        return fileService.upload(file, purpose, user);
    }

    /** GET /api/v1/files/{id}/content — 鉴权读取文件流。 */
    @GetMapping("/{id}/content")
    public void content(@PathVariable("id") Long id, HttpServletResponse response) throws IOException {
        CurrentUser user = CurrentUser.require();
        FileService.OpenFile open = fileService.open(id, user);
        response.setContentType(open.mimeType());
        response.setContentLengthLong(open.sizeBytes());
        response.setHeader("Cache-Control", "private, max-age=3600");
        try (InputStream in = open.resource().getInputStream()) {
            in.transferTo(response.getOutputStream());
        }
    }
}
