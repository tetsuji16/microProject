/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import java.io.IOException;
import java.util.Locale;
import java.util.ResourceBundle;

/** Report-only publication refusal; user messages do not reveal the destination path or report contents. */
final class ReportPdfPublicationFailure extends IOException {
    private static final long serialVersionUID = 1L;

    enum Reason {
        DESTINATION_UNAVAILABLE("destinationUnavailable"),
        DESTINATION_CHANGED("destinationChanged"),
        OUTPUT_IO("outputIo");
        private final String key;
        Reason(String key) { this.key=key; }
    }

    private final Reason reason;
    ReportPdfPublicationFailure(Reason reason, String detail) {
        super(detail); this.reason=reason;
    }
    ReportPdfPublicationFailure(IOException cause) {
        super("Report PDF output could not be completed",cause); this.reason=Reason.OUTPUT_IO;
    }
    ReportPdfPublicationFailure(org.openpdf.text.ExceptionConverter cause) {
        super("Report PDF output could not be completed",cause); this.reason=Reason.OUTPUT_IO;
        if (!(cause.getException() instanceof IOException)) throw new IllegalArgumentException("Not an OpenPDF IO failure");
    }
    Reason reason() { return reason; }

    String userMessage(Locale locale) {
        return ResourceBundle.getBundle("com.microproject.ui.export.ReportPdfErrors",locale,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)).getString(reason.key);
    }
}
