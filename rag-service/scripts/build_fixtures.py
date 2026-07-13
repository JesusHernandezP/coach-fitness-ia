from __future__ import annotations

from pathlib import Path
from tempfile import TemporaryDirectory

from fpdf import FPDF
from PIL import Image, ImageDraw, ImageFont

FIXTURE_DIRECTORY = Path(__file__).parents[1] / "tests" / "fixtures"
_FONT_PATH = Path("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf")


def build_text_guide(destination: Path) -> None:
    pdf = FPDF()
    pdf.set_auto_page_break(auto=True, margin=18)
    for text in (
        "Guía de entrenamiento. El descanso y una carga progresiva ayudan a sostener el hábito.",
        "Guía nutricional. La proteína diaria contribuye a conservar la masa muscular.",
    ):
        pdf.add_page()
        pdf.set_font("Helvetica", size=15)
        pdf.multi_cell(0, 10, text)
    pdf.output(destination)


def build_scanned_guide(destination: Path) -> None:
    if not _FONT_PATH.is_file():
        raise FileNotFoundError(f"Fixture font not found: {_FONT_PATH}")

    with TemporaryDirectory(prefix="rag-fixture-") as temporary_directory:
        image_path = Path(temporary_directory) / "scanned-page.png"
        image = Image.new("RGB", (1654, 2339), "white")
        draw = ImageDraw.Draw(image)
        font = ImageFont.truetype(str(_FONT_PATH), size=58)
        draw.multiline_text(
            (130, 260),
            "Hidratación diaria\n\n"
            "Bebe agua con regularidad antes,\n"
            "durante y después del ejercicio.",
            fill="black",
            font=font,
            spacing=28,
        )
        image.save(image_path, format="PNG")
        image.close()

        pdf = FPDF(unit="pt", format="A4")
        pdf.add_page()
        pdf.image(image_path, x=0, y=0, w=pdf.w, h=pdf.h)
        pdf.output(destination)


def main() -> None:
    FIXTURE_DIRECTORY.mkdir(parents=True, exist_ok=True)
    build_text_guide(FIXTURE_DIRECTORY / "text-guide.pdf")
    build_scanned_guide(FIXTURE_DIRECTORY / "scanned-guide.pdf")


if __name__ == "__main__":
    main()
