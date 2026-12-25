"""Makes app/src/main/assets/face_parts.tflite from Google's selfie_multiclass_256x256 model.

    pip install ai-edge-quantizer==0.10.1
    python tools/compress_model.py

Storing the weights as 8-bit numbers takes the file from 15.6 MB to 4.2 MB. The model still
calculates in floating point, so its answers stay almost the same. The original is by Google.
"""

import hashlib
import os
import urllib.request
import zipfile

from ai_edge_quantizer import quantizer, recipe

URL = ("https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_multiclass_256x256/"
       "float32/1/selfie_multiclass_256x256.tflite")
SHA256 = "c6748b1253a99067ef71f7e26ca71096cd449baefa8f101900ea23016507e0e0"
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
SOURCE = os.path.join(ROOT, "build", "selfie_multiclass_original.tflite")
OUTPUT = os.path.join(ROOT, "app", "src", "main", "assets", "face_parts.tflite")


def main():
    os.makedirs(os.path.dirname(SOURCE), exist_ok=True)
    urllib.request.urlretrieve(URL, SOURCE)
    with open(SOURCE, "rb") as file:
        if hashlib.sha256(file.read()).hexdigest() != SHA256:
            raise SystemExit("The downloaded model is not the expected one.")
    job = quantizer.Quantizer(SOURCE)
    job.load_quantization_recipe(recipe.weight_only_wi8_afp32())
    job.quantize().export_model(OUTPUT, overwrite=True)
    # The class names travel in a zip at the end of the file, which quantizing drops.
    with zipfile.ZipFile(SOURCE) as original, zipfile.ZipFile(OUTPUT, "a") as compressed:
        compressed.writestr(zipfile.ZipInfo("labels.txt"), original.read("labels.txt"))
    print(f"{os.path.getsize(OUTPUT) / 1048576:.1f} MB")


if __name__ == "__main__":
    main()
