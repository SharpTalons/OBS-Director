/*
OBS Director
Copyright (C) 2026 SharpTalons

This program is free software; you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation; either version 2 of the License, or
(at your option) any later version.
*/

#pragma once

#include <QPixmap>
#include <QString>

/* a QR code of text, black on white with the quiet border around it, size px square: the browser
 * link that a phone's camera scans to open OBS Director (plugin and PC app) */
QPixmap qrPixmap(const QString &text, int size, qreal dpr = 2.0);
