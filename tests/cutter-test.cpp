/*
OBS Director: tests for Clip Cutter's engine (clip-cutter/cutter-engine.*), with the ffmpeg and
ffprobe on the PATH. Run by CI (.github/workflows/plugin-tests.yaml):

  /usr/lib/qt6/libexec/moc clip-cutter/cutter-engine.hpp -o moc_cutter-engine.cpp
  g++ -std=c++17 -fPIC -Isrc -Iclip-cutter $(pkg-config --cflags Qt6Core) tests/cutter-test.cpp \
      clip-cutter/cutter-engine.cpp moc_cutter-engine.cpp src/booth-lists.cpp $(pkg-config --libs Qt6Core) -o cutter-test
  ./cutter-test
*/
#include "booth-lists.hpp"
#include "clip-model.hpp"
#include "cutter-engine.hpp"

#include <QCoreApplication>
#include <QDir>
#include <QElapsedTimer>
#include <QFileInfo>
#include <QJsonDocument>
#include <QProcess>
#include <QTemporaryDir>
#include <cstdio>
#include <filesystem>
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); fails++; } } while (0)

static double duration(const QString &file)
{
	QProcess p;
	p.start("ffprobe", {"-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", file});
	p.waitForFinished(30000);
	return p.readAllStandardOutput().trimmed().toDouble();
}

/* runs the event loop until [done] or [ms] pass */
template<typename F> static bool waitFor(F done, int ms)
{
	QElapsedTimer t;
	t.start();
	bool is = false;
	while (!(is = done()) && t.elapsed() < ms)
		QCoreApplication::processEvents(QEventLoop::AllEvents, 50);
	return is;
}

/* the editor's sums: cut-outs, snapping to a pause, Tighten, silences, undo, times */
static void testModel()
{
	// 30 s of speech-like sound at 8 kHz: quiet for the first 1.2 s, 10.0-12.5 s and after 28.5 s
	QByteArray pcm;
	for (int i = 0; i < 30 * 8000; i++) {
		const double t = i / 8000.0;
		const bool quiet = t < 1.2 || (t >= 10.0 && t < 12.5) || t >= 28.5;
		const qint16 v = quiet ? qint16((i * 7) % 60 - 30) : qint16(((i / 20) % 2 ? 1 : -1) * 9000);
		pcm.append(reinterpret_cast<const char *>(&v), 2);
	}
	Outline o;
	int carry = 0;
	float carryPeak = 0;
	o.addPcm(pcm.left(12346), 8000, &carry, &carryPeak); // in uneven pieces, as FFmpeg sends it
	o.addPcm(pcm.mid(12346), 8000, &carry, &carryPeak);
	CHECK(o.peaks.size() == 3000);
	CHECK(o.endMs() == 30000);

	// a handle near the pause lands in it; one far from any pause stays put
	const qint64 snapped = o.snap(9900, 300);
	CHECK(snapped >= 10000 && snapped <= 10200);
	CHECK(o.snap(5000, 300) == 5000);

	ClipEdit e;
	e.from = 0;
	e.to = 30000;
	// Tighten trims the quiet start and end, keeping 150 ms of breath
	const ClipEdit tight = o.tighten(e);
	CHECK(tight.from >= 1000 && tight.from <= 1100);
	CHECK(tight.to >= 28500 && tight.to <= 28700);

	// the 2.5 s silence is offered, trimmed 200 ms each side; the edges are left to Tighten
	const auto quiet = o.silences(tight);
	CHECK(quiet.size() == 1);
	CHECK(quiet.value(0).first >= 10150 && quiet.value(0).first <= 10250);
	CHECK(quiet.value(0).second >= 12250 && quiet.value(0).second <= 12350);

	// cut-outs merge, stay inside, can't leave under a second; Bring back removes one
	ClipEdit c = tight;
	CHECK(c.cutOut(quiet[0].first, quiet[0].second));
	CHECK(c.skips.size() == 1);
	CHECK(o.silences(c).isEmpty());
	CHECK(c.cutOut(12000, 13000)); // overlaps: joined
	CHECK(c.skips.size() == 1 && c.skips[0].second == 13000);
	CHECK(!c.cutOut(c.from, c.to)); // nothing would be left
	CHECK(c.kept() == (c.to - c.from) - (13000 - c.skips[0].first));
	CHECK(c.bringBack(12500) && c.skips.isEmpty());
	CHECK(!c.bringBack(12500));

	// to and from the booth list's JSON
	c.cutOut(5000, 6000);
	c.title = "Welcome";
	const QJsonObject j = c.applyTo(QJsonObject{{"id", "x"}, {"by", "Ana"}});
	CHECK(j.value("by").toString() == "Ana" && j.value("title").toString() == "Welcome");
	CHECK(ClipEdit::fromJson(j) == c);

	// undo and redo
	EditHistory h;
	h.reset(e);
	h.push(tight);
	h.push(tight); // the same again: nothing new
	h.push(c);
	CHECK(h.undo() == tight);
	CHECK(h.undo() == e);
	CHECK(!h.canUndo());
	CHECK(h.redo() == tight);
	h.push(e);
	CHECK(!h.canRedo());

	// times
	CHECK(hmsMs(3723456) == "01:02:03.456");
	CHECK(parseHms("01:02:03.456") == 3723456);
	CHECK(parseHms("02:03.5") == 123500);
	CHECK(parseHms("75") == 75000);
	CHECK(parseHms("1:00:00") == 3600000);
	CHECK(parseHms("soon") == -1);
}

/* a small made video; [rate] may be a fraction */
static bool make(const QString &path, const QString &size, const char *rate, int seconds = 6)
{
	QProcess p;
	p.start("ffmpeg", {"-hide_banner", "-loglevel",
			   "error",        "-y",
			   "-f",           "lavfi",
			   "-i",           QString("testsrc2=s=%1:r=%2:d=%3").arg(size, rate).arg(seconds),
			   "-f",           "lavfi",
			   "-i",           QString("sine=f=440:d=%1").arg(seconds),
			   "-c:v",         "libx264",
			   "-preset",      "ultrafast",
			   "-pix_fmt",     "yuv420p",
			   "-c:a",         "aac",
			   "-shortest",    path});
	return p.waitForFinished(120000) && p.exitCode() == 0;
}

static QString sizeOf(const QString &file)
{
	QProcess p;
	p.start("ffprobe", {"-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of",
			    "csv=s=x:p=0", file});
	p.waitForFinished(30000);
	return QString::fromLatin1(p.readAllStandardOutput()).trimmed().section('\n', 0, 0);
}

/* the picture's size and frame rate, and the copies for a phone, on real videos */
static void testSizes()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	CHECK(make(dir.filePath("hd.mkv"), "1920x1080", "30000/1001"));
	CHECK(make(dir.filePath("sd.mkv"), "854x480", "25", 3));
	CHECK(make(dir.filePath("upright.mkv"), "540x960", "30", 3));
	CHECK(make(dir.filePath("flat.mp4"), "960x540", "30", 3));
	{
		QProcess p; /* a phone's film held upright: stored flat, with a turn to apply */
		p.start("ffmpeg", {"-hide_banner", "-loglevel", "error", "-y", "-display_rotation", "90", "-i",
				   dir.filePath("flat.mp4"), "-c", "copy", dir.filePath("turned.mp4")});
		CHECK(p.waitForFinished(60000) && p.exitCode() == 0);
	}
	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.save();
	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &f) {
		return QFileInfo::exists(dir.filePath(f)) ? dir.filePath(f) : QString();
	};
	booth.writeState(true, false); /* OBS records: "after" jobs wait, pictures are still found */

	CutterEngine e;
	e.probeRetryMs = 200;
	const auto look = [&](const QString &file) {
		booth.list(file);
		waitFor(
			[&] {
				e.tick();
				return !BoothFiles::recordingVideo(file).isEmpty();
			},
			20000);
		return BoothFiles::recordingVideo(file);
	};
	const auto is = [](const QJsonObject &v, int w, int h, double fps) {
		return v.value("w").toInt() == w && v.value("h").toInt() == h && v.value("fps").toDouble() == fps;
	};
	QJsonObject v = look("hd.mkv");
	CHECK(is(v, 1920, 1080, 29.97) && v.value("fpsNum").toInt() == 30000 && !v.contains("bytes"));
	CHECK(is(look("sd.mkv"), 854, 480, 25));
	CHECK(is(look("upright.mkv"), 540, 960, 30));
	CHECK(is(look("turned.mp4"), 540, 960, 30));
	CHECK(booth.reloadChanged().size() == 4);
	CHECK(QDir(BoothFiles::mediaWanted()).entryList({"*.json"}, QDir::Files).isEmpty());

	// a recording that can't be read yet stays unknown and is tried again
	{
		QFile f(dir.filePath("growing.mkv"));
		CHECK(f.open(QIODevice::WriteOnly));
		f.write("not yet");
	}
	booth.list("growing.mkv");
	for (int i = 0; i < 4; i++) {
		e.tick();
		waitFor([] { return false; }, 150);
	}
	CHECK(BoothFiles::recordingVideo("growing.mkv").isEmpty());
	CHECK(QFile::remove(dir.filePath("growing.mkv")));
	CHECK(make(dir.filePath("growing.mkv"), "640x360", "30", 2));
	CHECK(is(look("growing.mkv"), 640, 360, 30));

	// a job knows its picture while it waits, and the finished file's with its size
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	QJsonObject out;
	const auto view = [&](const QString &id) {
		for (const QJsonValue &j : booth.jobs())
			if (j.toObject().value("id").toString() == id)
				return j.toObject();
		return QJsonObject();
	};
	const auto extract = [&](const QString &file) {
		CHECK(booth.request(file, ctl, "c", "after",
				    QJsonObject{{"id", "c"}, {"from", 500}, {"to", 2000}, {"title", file}}, &out)
			      .isEmpty());
		return out.value("job").toObject().value("id").toString();
	};
	CHECK(make(dir.filePath("new.mkv"), "1280x720", "50", 3));
	const QString waiting = extract("new.mkv");
	waitFor(
		[&] {
			e.tick();
			return view(waiting).contains("video");
		},
		20000);
	CHECK(view(waiting).value("state").toString() == "waiting");
	CHECK(is(view(waiting).value("video").toObject(), 1280, 720, 50));
	CHECK(!view(waiting).value("video").toObject().contains("bytes"));
	const QString hd = extract("hd.mkv"), upright = extract("upright.mkv"), sd = extract("sd.mkv");
	booth.writeState(false, false);
	const auto done = [&](const QString &id) {
		waitFor(
			[&] {
				e.tick();
				return view(id).value("state").toString() == "done";
			},
			120000);
		return view(id);
	};
	for (const QString &id : {waiting, hd, upright, sd}) {
		const QJsonObject j = done(id);
		CHECK(j.value("video").toObject().value("bytes").toInteger() ==
		      QFileInfo(j.value("output").toString()).size());
	}
	CHECK(is(view(hd).value("video").toObject(), 1920, 1080, 29.97));

	// a video finished before sizes were noted gets its size too
	const QString hdStatus = QDir(BoothFiles::status()).filePath(hd + ".json");
	QJsonObject st = BoothFiles::readJson(hdStatus);
	st.remove("video");
	BoothFiles::writeJson(hdStatus, st);
	waitFor(
		[&] {
			e.tick();
			return view(hd).value("video").toObject().contains("bytes");
		},
		20000);
	CHECK(view(hd).value("video").toObject().value("bytes").toInteger() > 0);

	// copies for a phone: by the shorter side, even numbers
	const auto copy = [&](const QString &id, const char *quality) {
		BoothFiles::PhoneVideo p;
		CHECK(BoothFiles::phoneVideo(view(id), quality, "Phone", "id", &p).isEmpty());
		if (!p.path.isEmpty())
			return p.path;
		const QString copyId = p.copyId;
		const QJsonObject j = done(copyId);
		CHECK(j.value("video").toObject().value("bytes").toInteger() > 0);
		p = {};
		CHECK(BoothFiles::phoneVideo(view(id), quality, "Phone", "id", &p).isEmpty());
		return p.path;
	};
	QString made = copy(hd, "720");
	CHECK(sizeOf(made) == "1280x720");
	CHECK(view(hd + "-720").value("video").toObject().value("w").toInt() == 1280);
	CHECK(sizeOf(copy(hd, "480")) == "854x480");
	CHECK(sizeOf(copy(upright, "480")) == "480x854");
	CHECK(sizeOf(copy(upright, "360")) == "360x640");
	// at or above its own size: the video itself, no job
	CHECK(copy(sd, "720") == view(sd).value("output").toString());
	CHECK(view(sd + "-720").isEmpty());
	// its size not known when asked: the PC app looks, and makes no larger copy
	QJsonObject unknown = view(sd);
	unknown.remove("video");
	BoothFiles::PhoneVideo p;
	CHECK(BoothFiles::phoneVideo(unknown, "1080", "Phone", "id", &p).isEmpty());
	CHECK(p.added);
	CHECK(done(sd + "-1080").value("output") == view(sd).value("output"));
	CHECK(!QFileInfo::exists(QDir(BoothFiles::phoneCopies()).filePath(sd + "-1080.mp4")));
	p = {};
	CHECK(BoothFiles::phoneVideo(unknown, "1080", "Phone", "id", &p).isEmpty());
	CHECK(p.path == view(sd).value("output").toString());
}

/* Two clips that would get the same file name (same person, same day, no title): each job keeps
 * its own video. */
static void testSameName()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	CHECK(make(dir.filePath(file), "320x180", "30", 20));
	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.marginSec = 0;
	s.save();
	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &) {
		return dir.filePath(file);
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	CutterEngine e;
	QJsonObject out;
	const auto view = [&](const QString &id) {
		for (const QJsonValue &j : booth.jobs())
			if (j.toObject().value("id").toString() == id)
				return j.toObject();
		return QJsonObject();
	};
	const auto done = [&](const QString &id) {
		waitFor(
			[&] {
				e.tick();
				return view(id).value("state").toString() == "done";
			},
			120000);
		CHECK(view(id).value("state").toString() == "done");
	};
	const auto extract = [&](const QString &clip, int from, int to) {
		CHECK(booth.request(file, ctl, clip, "now", QJsonObject{{"id", clip}, {"from", from}, {"to", to}}, &out)
			      .isEmpty());
		const QString id = out.value("job").toObject().value("id").toString();
		done(id);
		return id;
	};
	/* the length of what a phone gets for this job; -1 when it gets nothing */
	const auto fetched = [&](const QString &id) {
		BoothFiles::PhoneVideo p;
		if (!BoothFiles::phoneVideo(view(id), "full", "Phone", "id", &p).isEmpty())
			return -1.0;
		return duration(p.path);
	};
	const auto about = [](double got, double want) {
		return got > want - 0.4 && got < want + 0.4;
	};
	const QString a = extract("a", 1000, 3000), b = extract("b", 5000, 10000);
	CHECK(about(fetched(a), 2));
	CHECK(about(fetched(b), 5));
	CHECK(view(a).value("output") != view(b).value("output"));
	// one is deleted and extracted again: neither hands out the other
	CHECK(QFile::remove(view(a).value("output").toString()));
	CHECK(fetched(a) < 0);
	CHECK(about(fetched(b), 5));
	const QString again = extract("a", 1000, 3000);
	CHECK(about(fetched(again), 2));
	CHECK(about(fetched(b), 5));
	CHECK(fetched(a) < 0 || about(fetched(a), 2));

	// the same clip cut again, shorter: the earlier video is renamed, and its job follows,
	// with the copy job that stood for it
	const auto output = [&](const QString &id) {
		return view(id).value("output").toString();
	};
	const auto setState = [](const QString &id, const QJsonObject &with) {
		const QString path = QDir(BoothFiles::status()).filePath(id + ".json");
		QJsonObject o = BoothFiles::readJson(path);
		for (auto it = with.begin(); it != with.end(); ++it)
			o[it.key()] = it.value();
		BoothFiles::writeJson(path, o);
	};
	BoothFiles::PhoneVideo p;
	CHECK(BoothFiles::phoneVideo(view(b), "720", "Phone", "id", &p).isEmpty()); /* 180 high: no copy */
	CHECK(p.path == output(b));
	const QString plain = output(b);
	const QString b2 = extract("b", 5000, 8000);
	CHECK(output(b2) == plain);
	CHECK(output(b).endsWith(" (earlier 1).mp4"));
	CHECK(about(fetched(b), 5) && about(fetched(b2), 3));
	{
		BoothLists after; /* and after a restart */
		bool found = false;
		for (const QJsonValue &j : after.jobs())
			if (j.toObject().value("id").toString() == b)
				found = j.toObject().value("output").toString() == output(b);
		CHECK(found);
	}
	// stopped half way through such a rename (the second name is there, the job not yet told)
	const QString half =
		QFileInfo(plain).absoluteDir().filePath(QFileInfo(plain).completeBaseName() + " (earlier 2).mp4");
	std::filesystem::create_hard_link(QFileInfo(plain).filesystemAbsoluteFilePath(),
					  QFileInfo(half).filesystemAbsoluteFilePath());
	CHECK(about(fetched(b2), 3)); /* still the job's */
	const QString b3 = extract("b", 5000, 9000);
	CHECK(output(b3) == plain && output(b2) == half);
	CHECK(about(fetched(b), 5) && about(fetched(b2), 3) && about(fetched(b3), 4));
	// a copy asked for before its video was renamed copies it from where it is now
	CHECK(make(dir.filePath("big.mkv"), "1280x720", "30", 3));
	booth.resolve = [&](const QString &f) {
		return dir.filePath(f == "big.mkv" ? f : file);
	};
	CHECK(booth.request("big.mkv", ctl, "g", "now", QJsonObject{{"id", "g"}, {"from", 0}, {"to", 2000}}, &out)
		      .isEmpty());
	const QString g = out.value("job").toObject().value("id").toString();
	done(g);
	p = {};
	CHECK(BoothFiles::phoneVideo(view(g), "480", "Phone", "id", &p).isEmpty() && p.added);
	const QString moved = dir.filePath("moved.mp4");
	CHECK(QFile::rename(output(g), moved));
	setState(g, {{"output", moved}});
	done(g + "-480");

	// records from before: two clips' jobs naming one file, and no "finished" in them
	for (const QString &id : {a, b3}) {
		const QString path = QDir(BoothFiles::status()).filePath(id + ".json");
		QJsonObject o = BoothFiles::readJson(path);
		o.remove("finished");
		o.remove("video");
		BoothFiles::writeJson(path, o);
	}
	const qint64 written = QFileInfo(output(b3)).lastModified().toMSecsSinceEpoch();
	setState(a, {{"output", output(b3)}, {"updated", written - 60000}});
	setState(b3, {{"updated", written + 5}});
	CHECK(view(a).value("state").toString() == "missing" && !view(a).contains("output"));
	CHECK(fetched(a) < 0);
	CHECK(about(fetched(b3), 4)); /* the one that wrote it keeps it */
	// the times can't tell (a touched file): the length each made does
	setState(b3, {{"updated", written - 60000}});
	CHECK(fetched(a) < 0 && about(fetched(b3), 4));
	setState(b3, {{"updated", written + 5}});
	// the PC app writes it down, and drops the copy made from the wrong one
	const QString copyId = a + "-480";
	BoothFiles::writeJson(QDir(BoothFiles::jobs()).filePath(copyId + ".json"),
			      QJsonObject{{"id", copyId}, {"kind", "phone"}, {"of", a}});
	setState(copyId, {{"state", "done"}});
	const QString copy = QDir(BoothFiles::phoneCopies()).filePath(copyId + ".mp4");
	QDir().mkpath(BoothFiles::phoneCopies());
	CHECK(QFile::copy(output(b3), copy));
	e.tick();
	CHECK(!QFileInfo::exists(copy) && view(copyId).isEmpty());
	CHECK(BoothFiles::readJson(QDir(BoothFiles::status()).filePath(a + ".json")).value("state") == "missing");
	// and it stays so once the other clip's job has moved on
	const QString b4 = extract("b", 5000, 8500);
	CHECK(view(a).value("state").toString() == "missing" && fetched(a) < 0);
	CHECK(about(fetched(b3), 4) && about(fetched(b4), 3.5));
	// extracted again, it has its own
	e.retry(a);
	done(a);
	CHECK(about(fetched(a), 2) && !view(a).contains("reason"));
}

/* ffmpeg as the engine sees it in these tests: a script that notes what each piece and join is
 * written to, and can damage a file the way two writers did at the booth */
struct Wrapped {
	QDir dir;
	QString script, log;
	explicit Wrapped(const QString &d) : dir(d), script(dir.filePath("ffmpeg.sh")), log(dir.filePath("runs.txt"))
	{
		QFile f(script);
		CHECK(f.open(QIODevice::WriteOnly));
		f.write(QString(R"sh(#!/bin/sh
cd '%1'
for out; do :; done
case "$*" in
*"-f concat"*)
  echo "join $out" >> runs.txt
  if [ -e short-join ]; then
    ffmpeg "$@" && ffmpeg -v error -y -i "$out" -t "$(cat short-join)" -c copy "$out.cut.mp4" && mv "$out.cut.mp4" "$out"
    exit
  fi
  if [ -e damage-at-join ]; then
    rm damage-at-join
    printf '\000\000\000\000\000\000\000\000' | dd of="$(dirname "$out")/p0000.mkv" bs=1 seek=100 conv=notrunc 2>/dev/null
  fi ;;
*"-f matroska"*)
  echo "piece $out" >> runs.txt
  [ -e slow ] && sleep 1
  if [ -e disk-full ]; then echo "$out: No space left on device" >&2; exit 1; fi
  if [ -e damage-pieces ] || { [ -e damage-copies ] && echo "$*" | grep -q -- "-c copy"; }; then
    ffmpeg "$@" || exit 1
    printf '\000\000\000\000\000\000\000\000' | dd of="$out" bs=1 seek=100 conv=notrunc 2>/dev/null
    exit 0
  fi ;;
esac
exec ffmpeg "$@"
)sh")
				.arg(dir.absolutePath())
				.toUtf8());
		f.close();
		f.setPermissions(QFile::ReadOwner | QFile::WriteOwner | QFile::ExeOwner);
	}
	/* an ffprobe that can be slow to count, or replace a file just after reading it */
	QString probe() const
	{
		const QString path = dir.filePath("ffprobe.sh");
		QFile f(path);
		CHECK(f.open(QIODevice::WriteOnly));
		f.write(QString(R"sh(#!/bin/sh
cd '%1'
for out; do :; done
echo "probe $out" >> runs.txt
case "$*" in *count_packets*) [ -e slow-probe ] && exec sleep 20 ;; esac
if [ -e swap ] && [ "$out" = "$(cat swap)" ]; then
  ffprobe "$@"; rc=$?; rm swap; cp with.mkv "$out"; exit $rc
fi
exec ffprobe "$@"
)sh")
				.arg(dir.absolutePath())
				.toUtf8());
		f.close();
		f.setPermissions(QFile::ReadOwner | QFile::WriteOwner | QFile::ExeOwner);
		return path;
	}
	void set(const char *flag, const QString &with) const
	{
		QFile f(dir.filePath(flag));
		CHECK(f.open(QIODevice::WriteOnly) && f.write(with.toUtf8()) >= 0);
	}
	QStringList runs(const QString &kind) const
	{
		QFile f(log);
		QStringList found;
		if (f.open(QIODevice::ReadOnly))
			for (const QString &line : QString::fromUtf8(f.readAll()).split('\n'))
				if (line.startsWith(kind + ' '))
					found << line.mid(kind.size() + 1);
		return found;
	}
	void set(const char *flag) const
	{
		QFile f(dir.filePath(flag));
		CHECK(f.open(QIODevice::WriteOnly));
	}
	void clear(const char *flag) const { QFile::remove(dir.filePath(flag)); }
};

static bool decodes(const QString &file)
{
	QProcess p;
	p.start("ffmpeg", {"-v", "error", "-i", file, "-f", "null", "-"});
	return p.waitForFinished(60000) && p.exitCode() == 0 && p.readAllStandardError().trimmed().isEmpty();
}

/* pieces: never two writers on one, never one accepted unchecked */
static void testPieces()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	CHECK(make(dir.filePath(file), "320x180", "30", 12));
	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.marginSec = 0;
	s.save();
	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &) {
		return dir.filePath(file);
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	Wrapped w(d.path());
	CutterEngine e;
	e.ffmpeg = w.script;
	e.pieceSec = 2;
	QJsonObject out;
	int n = 0;
	/* a 6 s clip, 3 pieces */
	const auto ask = [&] {
		const QString clip = QString("p%1").arg(++n);
		CHECK(booth.request(file, ctl, clip, "now",
				    QJsonObject{{"id", clip}, {"from", 2000}, {"to", 8000}, {"title", clip}}, &out)
			      .isEmpty());
		return out.value("job").toObject().value("id").toString();
	};
	const auto st = [](const QString &id) {
		return BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
	};
	const auto state = [&](const QString &id) {
		return st(id).value("state").toString();
	};
	const auto finish = [&](const QString &id) {
		waitFor(
			[&] {
				e.tick();
				return state(id) == "done" || state(id) == "failed";
			},
			90000);
		return state(id);
	};
	const auto right = [&](const QString &id) {
		const QString video = st(id).value("output").toString();
		const double got = duration(video);
		return got > 5.6 && got < 6.4 && decodes(video);
	};
	const auto work = [](const QString &id) {
		return QDir(QDir(BoothFiles::root()).filePath("cutter/work/" + id));
	};

	// every start of ffmpeg writes to a name of its own, so one left running can't share it
	QString id = ask();
	CHECK(finish(id) == "done" && right(id));
	QStringList names = w.runs("piece");
	CHECK(names.size() == 3);
	for (const QString &name : names)
		CHECK(!name.endsWith(".mkv.part"));
	QFile::remove(w.log);

	// an ffmpeg left over from an app that died, still writing the old name with another encoder
	{
		id = ask();
		CHECK(work(id).mkpath("."));
		QProcess orphan;
		orphan.start("ffmpeg", {"-v", "error", "-y", "-re", "-f", "lavfi", "-i", "testsrc=s=320x180:r=30:d=3",
					"-c:v", "mpeg4", "-f", "matroska", work(id).filePath("p0000.mkv.part")});
		CHECK(orphan.waitForStarted(5000));
		CHECK(finish(id) == "done" && right(id));
		orphan.kill();
		orphan.waitForFinished(5000);
		QFile::remove(w.log);
	}

	// paused and resumed before the killed ffmpeg has answered: its answer counts for nothing
	id = ask();
	w.set("slow");
	e.tick();
	waitFor([&] { return !w.runs("piece").isEmpty(); }, 10000);
	e.setPaused(id, true);
	e.setPaused(id, false);
	e.tick();
	w.clear("slow");
	CHECK(finish(id) == "done" && right(id));
	CHECK(st(id).value("attempt").toInt() == 0);
	QFile::remove(w.log);

	// a damaged piece left from before is found and made again, and another run's leftover goes
	id = ask();
	CHECK(work(id).mkpath("."));
	const QString bad = work(id).filePath("p0000.mkv"), left = work(id).filePath("p0001.mkv.dead.part");
	CHECK(make(bad, "320x180", "30", 2));
	{
		QFile f(bad);
		CHECK(f.open(QIODevice::ReadWrite) && f.seek(100) && f.write(QByteArray(8, '\0')) == 8);
		QFile g(left);
		CHECK(g.open(QIODevice::WriteOnly));
	}
	e.tick();
	CHECK(!QFileInfo::exists(left));
	CHECK(finish(id) == "done" && right(id));
	CHECK(st(id).value("attempt").toInt() == 0);
	CHECK(w.runs("piece").size() == 3);
	QFile::remove(w.log);

	// damaged between its check and the join: that piece alone is made again
	id = ask();
	w.set("damage-at-join");
	CHECK(finish(id) == "done" && right(id));
	CHECK(st(id).value("attempt").toInt() == 0);
	CHECK(w.runs("piece").size() == 4 && w.runs("join").size() == 2);
	QFile::remove(w.log);

	// a fast copy that keeps coming out damaged is cut exactly instead
	CutterSettings f = CutterSettings::load();
	f.exact = false;
	f.save();
	e.settings.exact = false;
	id = ask();
	w.set("damage-copies");
	CHECK(finish(id) == "done");
	w.clear("damage-copies");
	CHECK(decodes(st(id).value("output").toString()));
	CHECK(duration(st(id).value("output").toString()) > 5.0);
	f.exact = true;
	f.save();
	e.settings.exact = true;
	QFile::remove(w.log);

	// nothing comes out right: the job fails, in words
	id = ask();
	w.set("damage-pieces");
	CHECK(finish(id) == "failed");
	w.clear("damage-pieces");
	CHECK(st(id).value("errorCode").toString() == "piece_damaged");
	CHECK(st(id).value("error").toString().contains("recording at 00:00:02"));
	CHECK(!st(id).value("error").toString().contains('/') && !st(id).value("detail").toString().isEmpty());
	CHECK(QFileInfo(QDir(BoothFiles::root()).filePath("cutter/work/log.txt")).size() > 0);
	// "Extract again" on it works
	e.retry(id);
	CHECK(finish(id) == "done" && right(id));
	CHECK(!st(id).value("errorCode").isString() && !st(id).value("error").isString());

	// no room: it waits and says why, and carries on by itself when there is
	const auto plain = [&](const QString &job, const char *code) {
		const QString words = st(job).value("error").toString();
		CHECK(st(job).value("errorCode").toString() == code);
		CHECK(!words.isEmpty() && !words.contains('/') && !words.contains('\\') && !words.contains("ffmpeg") &&
		      !words.contains('['));
		bool told = false; /* and the devices get the code, not the program's words */
		for (const QJsonValue &v : booth.jobs())
			if (v.toObject().value("id").toString() == job)
				told = v.toObject().value("errorCode").toString() == code &&
				       !v.toObject().contains("detail");
		CHECK(told);
	};
	const auto real = e.freeBytes;
	/* enough for the videos folder's 2 GB rule, not for this clip in the work folder */
	const QString videos = e.settings.videosDir();
	e.freeBytes = [videos](const QString &folder) {
		return folder == videos ? 3LL << 30 : 10LL << 20;
	};
	id = ask();
	waitFor(
		[&] {
			e.tick();
			return st(id).value("errorCode").toString() == "disk_full";
		},
		20000);
	CHECK(state(id) == "waiting" && !e.busy());
	plain(id, "disk_full");
	e.freeBytes = real;
	e.retry(id);
	CHECK(finish(id) == "done");

	// a recording that can't be read, and one that is gone
	const auto from = [&](const QString &recording) {
		booth.resolve = [&](const QString &) {
			return dir.filePath(recording);
		};
		const QString job = ask();
		return job;
	};
	{
		QFile f(dir.filePath("broken.mkv"));
		CHECK(f.open(QIODevice::WriteOnly) && f.write(QByteArray(100000, 'x')) == 100000);
	}
	id = from("broken.mkv");
	CHECK(finish(id) == "failed");
	plain(id, "recording_unreadable");
	CHECK(st(id).value("detail").toString().contains("broken.mkv"));
	id = from("gone.mkv");
	waitFor(
		[&] {
			e.tick();
			return state(id) == "missing";
		},
		20000);
	plain(id, "recording_missing");
}

/* what a second reader of the engine found */
static void testReview()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	CHECK(make(dir.filePath(file), "320x180", "30", 12));
	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.marginSec = 0;
	s.save();
	QString recording = file;
	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &) {
		return dir.filePath(recording);
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	Wrapped w(d.path());
	CutterEngine e;
	e.ffmpeg = w.script;
	e.ffprobe = w.probe();
	e.pieceSec = 2;
	QJsonObject out;
	int n = 0;
	const auto ask = [&](const QJsonArray &skips = {}) {
		const QString clip = QString("r%1").arg(++n);
		QJsonObject c{{"id", clip}, {"from", 2000}, {"to", 8000}, {"title", clip}, {"skips", skips}};
		CHECK(booth.request(file, ctl, clip, "now", c, &out).isEmpty());
		return out.value("job").toObject().value("id").toString();
	};
	const auto st = [](const QString &id) {
		return BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
	};
	const auto state = [&](const QString &id) {
		return st(id).value("state").toString();
	};
	const auto finish = [&](const QString &id) {
		waitFor(
			[&] {
				e.tick();
				return state(id) == "done" || state(id) == "failed" || state(id) == "missing";
			},
			60000);
		return state(id);
	};
	const auto length = [&](const QString &id) {
		return duration(st(id).value("output").toString());
	};
	const auto until = [&](const std::function<bool()> &is) {
		return waitFor(
			[&] {
				e.tick();
				return is();
			},
			30000);
	};

	// 1: a job begun as Fast keeps that layout after the setting changed, and the reverse
	for (const bool wasExact : {false, true}) {
		const QString id = ask();
		BoothFiles::writeJson(QDir(BoothFiles::status()).filePath(id + ".json"),
				      QJsonObject{{"state", "waiting"}, {"mode", wasExact ? "exact" : "fast"}});
		e.settings.exact = !wasExact;
		QFile::remove(w.log);
		CHECK(finish(id) == "done");
		CHECK(w.runs("piece").size() == (wasExact ? 3 : 1));
		e.settings.exact = true;
	}

	// 2: a check that takes too long is not a damaged piece
	{
		e.probeBaseMs = 700;
		const QString id = ask();
		w.set("slow-probe");
		QFile::remove(w.log);
		CHECK(until([&] { return state(id) == "waiting" && !e.busy() && !w.runs("piece").isEmpty(); }));
		CHECK(st(id).value("errorCode").toString() != "piece_damaged");
		CHECK(w.runs("piece").size() == 1);
		w.clear("slow-probe");
		e.probeBaseMs = 60000;
		e.retry(id);
		CHECK(finish(id) == "done");
		CHECK(w.runs("piece").size() == 3); /* the first was kept, and read through later */
	}

	// 3: the videos folder on another drive: copied beside its name, then renamed there
	{
		e.sameDrive = [](const QString &, const QString &) {
			return false;
		};
		const QString id = ask();
		CHECK(finish(id) == "done");
		CHECK(length(id) > 5.6 && length(id) < 6.4);
		const QDir made(QFileInfo(st(id).value("output").toString()).absolutePath());
		CHECK(made.entryList({"*.part"}, QDir::Files).isEmpty());
		e.sameDrive = {};
	}

	// 4: a clip that can never fit says so; a disk that fills up midway is waited out
	{
		const auto total = e.totalBytes;
		e.totalBytes = [](const QString &) {
			return 50LL << 20;
		};
		QString id = ask();
		CHECK(finish(id) == "failed");
		CHECK(st(id).value("errorCode").toString() == "disk_full");
		CHECK(st(id).value("error").toString().contains("even when it's empty"));
		e.totalBytes = total;
		id = ask();
		w.set("disk-full");
		CHECK(until([&] { return st(id).value("errorCode").toString() == "disk_full"; }));
		CHECK(state(id) == "waiting" && !e.busy());
		CHECK(st(id).value("error").toString().startsWith("Waiting for space on the PC"));
		w.clear("disk-full");
		e.retry(id);
		CHECK(finish(id) == "done");
	}

	// 5: a fast copy of many parts may be that much shorter
	{
		e.settings.exact = false;
		const QString id = ask(QJsonArray{QJsonArray{3000, 4000}, QJsonArray{5000, 6000}});
		w.set("short-join", "2.5"); /* 4 s asked, 3 parts */
		CHECK(finish(id) == "done");
		w.clear("short-join");
		e.settings.exact = true;
	}

	// 6: not H.264 and it can't be copied: the whole clip is cut exactly
	{
		QProcess p;
		p.start("ffmpeg", {"-v", "error", "-y", "-i", dir.filePath(file), "-c:v", "mpeg4", "-c:a", "aac",
				   dir.filePath("other.mkv")});
		CHECK(p.waitForFinished(60000) && p.exitCode() == 0);
		recording = "other.mkv";
		e.settings.exact = false;
		const QString id = ask();
		w.set("damage-copies");
		CHECK(finish(id) == "done");
		w.clear("damage-copies");
		CHECK(st(id).value("mode").toString() == "exact");
		CHECK(length(id) > 5.6 && length(id) < 6.4 && decodes(st(id).value("output").toString()));
		e.settings.exact = true;
		recording = file;
	}

	// 8: an answer about a file replaced meanwhile is dropped
	{
		CHECK(make(dir.filePath("swapped.mkv"), "640x360", "30", 2));
		CHECK(make(dir.filePath("with.mkv"), "320x240", "30", 2));
		w.set("swap", dir.filePath("swapped.mkv"));
		BoothFiles::wantVideo("swapped.mkv", dir.filePath("swapped.mkv"));
		CHECK(until([&] { return !BoothFiles::recordingVideo("swapped.mkv").isEmpty(); }));
		CHECK(BoothFiles::recordingVideo("swapped.mkv").value("w").toInt() == 320);
	}
	// and one that can't be read is tried a few times, not for ever
	{
		QFile f(dir.filePath("junk.mkv"));
		CHECK(f.open(QIODevice::WriteOnly) && f.write("junk") == 4);
		f.close();
		e.probeRetryMs = 20;
		QFile::remove(w.log);
		BoothFiles::wantVideo("junk.mkv", dir.filePath("junk.mkv"));
		QElapsedTimer t;
		t.start();
		waitFor(
			[&] {
				e.tick();
				return t.elapsed() > 3000;
			},
			10000);
		const qsizetype tried = w.runs("probe").filter("junk.mkv").size();
		CHECK(tried >= 3 && tried <= 6);
		QFile::remove(QDir(BoothFiles::mediaWanted()).filePath("junk.mkv.json"));
		e.probeRetryMs = 15000;
	}

	// 9: a part of the app is missing
	for (const bool probeGone : {true, false}) {
		const QString ffmpeg = e.ffmpeg, ffprobe = e.ffprobe;
		(probeGone ? e.ffprobe : e.ffmpeg) = dir.filePath("not-here");
		const QString id = ask();
		CHECK(finish(id) == "failed");
		CHECK(st(id).value("errorCode").toString() == "tools_missing");
		CHECK(st(id).value("error").toString().contains("Install OBS Director again"));
		e.ffmpeg = ffmpeg;
		e.ffprobe = ffprobe;
	}

	// 11: cut-outs past the clip's end take nothing away twice
	{
		const QString id = ask();
		const QString path = QDir(BoothFiles::jobs()).filePath(id + ".json");
		QJsonObject j = BoothFiles::readJson(path);
		QJsonArray sources = j.value("sources").toArray();
		QJsonObject src = sources[0].toObject();
		src["skips"] = QJsonArray{QJsonArray{9000, 10000}, QJsonArray{11000, 11500}};
		sources[0] = src;
		j["sources"] = sources;
		BoothFiles::writeJson(path, j);
		CHECK(finish(id) == "done" && length(id) > 5.6 && length(id) < 6.4);
	}
	// and "Start now" on the video being made leaves it being made
	{
		const QString id = ask();
		w.set("slow");
		CHECK(until([&] { return state(id) == "cutting"; }));
		e.startNow(id);
		CHECK(state(id) == "cutting");
		w.clear("slow");
		CHECK(finish(id) == "done");
	}
}

int main(int argc, char **argv)
{
	testModel();
	QCoreApplication app(argc, argv);
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	const QString rec = QDir(d.path()).filePath(file);
	// a 40 s "recording": a test picture and a tone, as OBS would make it (H.264 + AAC in MKV)
	QProcess mk;
	mk.start("ffmpeg", {"-hide_banner", "-loglevel", "error",   "-y",
			    "-f",           "lavfi",     "-i",      "testsrc2=s=320x180:r=30:d=40",
			    "-f",           "lavfi",     "-i",      "sine=f=440:d=40",
			    "-c:v",         "libx264",   "-preset", "ultrafast",
			    "-g",           "60",        "-c:a",    "aac",
			    "-shortest",    rec});
	mk.waitForFinished(120000);
	CHECK(QFileInfo::exists(rec));

	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &f) {
		return f == file ? rec : QString();
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	QJsonObject out, c{{"id", "a"}, {"from", 5000}, {"to", 25000}, {"title", "Sermon: grace"}};
	c["skips"] = QJsonArray{QJsonArray{10000, 12000}};
	CHECK(booth.sync(file, ctl, QJsonArray{c}, &out).isEmpty());

	// "after the service" waits while OBS records
	booth.writeState(true, false);
	CHECK(booth.request(file, ctl, "a", "after", {}, &out).isEmpty());
	const QString id = out.value("job").toObject().value("id").toString();

	CutterSettings s;
	s.outputDir = QDir(d.path()).filePath("videos");
	s.marginSec = 0.5;
	s.useGpu = false;
	s.save();

	{
		CutterEngine e;
		e.pieceSec = 4.0;
		e.tick();
		CHECK(!e.busy());
		CHECK(e.line().contains("service"));

		// the service ends: it starts; stop it after two pieces, as a power cut would
		booth.writeState(false, false);
		e.tick();
		CHECK(e.busy());
		waitFor([&] { return QFileInfo::exists(QDir(d.path()).filePath("cutter/work/" + id + "/p0001.mkv")); },
			60000);
		CHECK(QFileInfo::exists(QDir(d.path()).filePath("cutter/work/" + id + "/p0000.mkv")));
	} // the engine goes away mid-job

	{
		// a new Clip Cutter carries on from the pieces it had
		CutterEngine e;
		e.pieceSec = 4.0;
		QJsonObject ready;
		QObject::connect(&e, &CutterEngine::finished, [&](const QJsonObject &j) { ready = j; });
		e.start();
		waitFor([&] { return !ready.isEmpty(); }, 120000);
		CHECK(!ready.isEmpty());
		const QString video = ready.value("output").toString();
		CHECK(QFileInfo(video).fileName() == "2026-12-20 01 Sermon grace.mp4");
		// 4.5 s to 25.5 s, less the 2 s cut out: 19 s
		const double got = duration(video);
		std::printf("video length %.2f s\n", got);
		CHECK(got > 18.5 && got < 19.5);
		const QJsonObject st = BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
		CHECK(st.value("state").toString() == "done");
		CHECK(!QFileInfo::exists(QDir(d.path()).filePath("cutter/work/" + id)));

		// the same clip cut again keeps the earlier video
		CHECK(booth.request(file, ctl, "a", "now", {}, &out).isEmpty());
		ready = {};
		e.tick();
		waitFor([&] { return !ready.isEmpty(); }, 120000);
		CHECK(QFileInfo::exists(
			QFileInfo(video).absoluteDir().filePath("2026-12-20 01 Sermon grace (earlier 1).mp4")));

		// the plugin hears of it once
		booth.newlyDone();
	}

	{
		// a recording OBS remuxed to .mp4 is still found; a missing one is said so
		CutterEngine e;
		const QString mp4 = QDir(d.path()).filePath("2026-12-20 10-00-00.mp4");
		QFile::copy(rec, mp4);
		CHECK(e.locate(QDir(d.path()).filePath("2026-12-20 10-00-00.mov")) == mp4);
		CHECK(e.locate("/nowhere/x.mkv").isEmpty());
	}

	{
		// Fast copies: whole key frames, so a little longer, never shorter
		CutterSettings f = CutterSettings::load();
		f.exact = false;
		f.save();
		CutterEngine e;
		QJsonObject ready;
		QObject::connect(&e, &CutterEngine::finished, [&](const QJsonObject &j) { ready = j; });
		CHECK(booth.request(file, ctl, "p", "now", QJsonObject{{"id", "p"}, {"from", 30000}, {"to", 36000}},
				    &out)
			      .isEmpty());
		e.start();
		waitFor([&] { return !ready.isEmpty(); }, 120000);
		CHECK(!ready.isEmpty());
		const double got = duration(ready.value("output").toString());
		std::printf("fast video length %.2f s\n", got);
		CHECK(got >= 6.9 && got < 10.0);
	}

	testSizes();
	testSameName();
	testPieces();
	testReview();

	std::printf(fails ? "%d failed\n" : "all passed\n", fails);
	return fails ? 1 : 0;
}
