#pragma once

/*
 * Backups of the booth (0.28): one small file that holds the PC app's settings, the allowed
 * phones and browsers (the plugin keeps a copy of its list in the booth folder for this), the
 * PIN, the users and their lists, and the videos waiting to be made. Not the videos themselves.
 *
 * The PC app makes one a day into "Documents\OBS Director backups" (or a folder the person
 * chose, such as OneDrive or a USB stick) and keeps the last 14. After a reinstall, when the
 * booth folder is empty, it offers to put the newest one back.
 */

#include <QString>
#include <QStringList>

namespace BoothBackup {
/* "<Documents>/OBS Director backups" */
QString defaultFolder();
/* writes a backup into folder; its path, or empty with *error set */
QString make(const QString &folder, QString *error = nullptr);
/* puts a backup's files back into the booth folder; false with *error set if it couldn't */
bool restore(const QString &file, QString *error = nullptr);
/* the backups in folder, newest first */
QStringList list(const QString &folder);
/* keeps the newest keep backups in folder */
void prune(const QString &folder, int keep = 14);
/* the booth folder holds nothing to lose: no settings, users or allowed devices yet */
bool boothIsEmpty();
} // namespace BoothBackup
