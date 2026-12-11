package it.chalmers.gamma.adapter.primary.rpc.security;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import it.chalmers.gamma.rpc.v1.QrCode;
import java.util.Map;

/**
 * Draws QR codes on the server, so that secrets in them never go to another service. The web
 * interface draws the modules as an SVG path, which needs no inline script or style.
 */
final class QrCodes {

  private QrCodes() {}

  static QrCode of(String text) {
    BitMatrix matrix;
    try {
      matrix =
          new QRCodeWriter()
              .encode(
                  text,
                  BarcodeFormat.QR_CODE,
                  0,
                  0,
                  Map.of(
                      EncodeHintType.MARGIN,
                      4,
                      EncodeHintType.ERROR_CORRECTION,
                      ErrorCorrectionLevel.M));
    } catch (WriterException e) {
      throw new IllegalStateException("Could not create the QR code", e);
    }

    StringBuilder path = new StringBuilder();
    for (int y = 0; y < matrix.getHeight(); y++) {
      for (int x = 0; x < matrix.getWidth(); x++) {
        if (matrix.get(x, y)) {
          path.append('M').append(x).append(' ').append(y).append("h1v1h-1z");
        }
      }
    }

    return QrCode.newBuilder().setSize(matrix.getWidth()).setPath(path.toString()).build();
  }
}
