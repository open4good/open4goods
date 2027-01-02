# Image Processing Service

This module provides utilities for generating images using OpenAI and basic image manipulation with ImageMagick.

## Features

- Generate images through the OpenAI API.
- Convert and resize images via ImageMagick command line tools.
- Simple image analysis utilities.
- `ReducedImageReader`: decode an image once for its analysis, in less than 16 MB of pixels. Above that limit it skips
  pixels while reading, so the full-size image never reaches the heap. ImageMagick first converts the formats Java cannot
  read (WebP).

Build with Maven:

```bash
mvn clean install
```
