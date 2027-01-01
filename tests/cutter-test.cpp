/*
OBS Director: tests for Clip Cutter's engine (clip-cutter/cutter-engine.*), with the ffmpeg and
ffprobe on the PATH. Run by CI (.github/workflows/plugin-tests.yaml):

  /usr/lib/qt6/libexec/moc clip-cutter/cutter-engine.hpp -o moc_cutter-engine.cpp
  g++ -std=c++17 -fPIC -Isrc -Iclip-cutter $(pkg-config --cflags Qt6Core) tests/cutter-test.cpp \
      clip-cutter/cutter-engine.cpp clip-cutter/peaks.cpp moc_cutter-engine.cpp src/booth-lists.cpp $(pkg-config --libs Qt6Core) -o cutter-test
  ./cutter-test
*/
#include "booth-lists.hpp"
#include "clip-model.hpp"
#include "cutter-engine.hpp"
#include "peaks.hpp"

#include <QCoreApplication>
#include <QDir>
#include <QLockFile>
#include <QElapsedTimer>
#include <QFileInfo>
#include <QJsonDocument>
#include <QProcess>
#include <QRegularExpression>
#include <QTemporaryDir>
#include <cmath>
#include <optional>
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
	booth.writeState(false, true); /* OBS streams: jobs wait, pictures are still found */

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
		CHECK(booth.request(file, ctl, "c",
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
		CHECK(booth.request(file, ctl, clip, QJsonObject{{"id", clip}, {"from", from}, {"to", to}}, &out)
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
	CHECK(booth.request("big.mkv", ctl, "g", QJsonObject{{"id", "g"}, {"from", 0}, {"to", 2000}}, &out).isEmpty());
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
case "$*" in *"-f null"*) [ -e slow-null ] && exec sleep 20 ;; esac
if [ -e grow ]; then
  case "$*" in *"-f matroska"*)
    rm grow; ffmpeg "$@"; rc=$?; cp full.mkv growing.mkv; exit $rc ;;
  esac
fi
if [ -e no-picture-made ]; then case "$*" in *"-f matroska"*) exit 1 ;; esac; fi
# a stretch of the recording that nothing can be made from, nor decoded
if [ -e damaged-at ] && echo "$*" | grep -q -- "-ss $(cat damaged-at) "; then
  echo "Error while decoding stream" >&2
  exit 1
fi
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
  if [ -e damage-pieces ] || { [ -e damage-copies ] && echo "$*" | grep -q -- "make_zero"; }; then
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
		CHECK(booth.request(file, ctl, clip,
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

	// a stretch nothing can be made from: left out and said; with nothing else left, it fails
	id = ask();
	w.set("damaged-at", "4.000");
	CHECK(finish(id) == "done");
	CHECK(st(id).value("warning").toString() ==
	      "0:02 of this clip isn't in the video: the recording is damaged between 00:00:04 and 00:00:06.");
	CHECK(st(id).value("missing").toArray().size() == 1);
	CHECK(duration(st(id).value("output").toString()) > 3.4 && decodes(st(id).value("output").toString()));
	e.pieceSec = 10;
	w.set("damaged-at", "2.000");
	id = ask();
	CHECK(finish(id) == "failed" && st(id).value("errorCode").toString() == "piece_damaged");
	CHECK(st(id).value("error").toString() == "The recording is damaged between 00:00:02 and 00:00:08.");
	w.clear("damaged-at");
	e.pieceSec = 2;

	// nothing comes out right: the job fails, in words
	id = ask();
	w.set("damage-pieces");
	CHECK(finish(id) == "failed");
	w.clear("damage-pieces");
	CHECK(st(id).value("errorCode").toString() == "piece_damaged");
	CHECK(st(id).value("error").toString().contains("between 00:00:02 and 00:00:04"));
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
		CHECK(booth.request(file, ctl, clip, c, &out).isEmpty());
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
}

/* why, exactly: a clip that runs past the end of its recording is made from what there is */
static void testEnds()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	CHECK(make(dir.filePath(file), "320x180", "30", 20));
	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.save();
	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &) {
		return dir.filePath(file);
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	CutterEngine e;
	e.pieceSec = 4;
	QJsonObject out;
	int n = 0;
	const auto st = [](const QString &id) {
		return BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
	};
	const auto run = [&](int from, int to) {
		const QString clip = QString("e%1").arg(++n);
		CHECK(booth.request(file, ctl, clip, QJsonObject{{"id", clip}, {"from", from}, {"to", to}}, &out)
			      .isEmpty());
		const QString id = out.value("job").toObject().value("id").toString();
		waitFor(
			[&] {
				e.tick();
				const QString is = st(id).value("state").toString();
				return is == "done" || is == "failed" || is == "missing";
			},
			90000);
		return st(id);
	};
	const auto made = [&](const QJsonObject &o, double want) {
		const double got = duration(o.value("output").toString());
		const bool right = o.value("state").toString() == "done" && got > want - 0.6 &&
				   got < want + (e.settings.exact ? 0.6 : 9.0);
		if (!right)
			std::printf("  wanted %.1f s, got %.1f s: %s %s / %s\n", want, got,
				    qPrintable(o.value("state").toString()), qPrintable(o.value("error").toString()),
				    qPrintable(o.value("detail").toString()));
		return right;
	};
	for (const bool exact : {true, false}) {
		e.settings.exact = exact;
		e.settings.marginSec = 0;
		// inside
		QJsonObject o = run(2000, 8000);
		CHECK(made(o, 6) && !o.value("warning").isString() && !o.value("missing").isArray());
		// 0.3 s past the end: nothing to say
		o = run(14000, 20300);
		CHECK(made(o, 6) && !o.value("warning").isString());
		// 3 s and 45 s past the end
		for (const int past : {3, 45}) {
			o = run(14000, 20000 + past * 1000);
			CHECK(made(o, 6));
			CHECK(o.value("warning").toString() ==
			      QString("The last 0:%1 of this clip isn't in the video: the recording stopped at 00:00:20.")
				      .arg(past, 2, 10, QChar('0')));
			const QJsonObject gap = o.value("missing").toArray().at(0).toObject();
			CHECK(std::abs(gap.value("from").toInt() - 20000) < 100 &&
			      gap.value("to").toInt() == 20000 + past * 1000);
		}
		// starts past the end
		o = run(25000, 30000);
		CHECK(o.value("state").toString() == "failed" && o.value("errorCode").toString() == "nothing_captured");
		CHECK(o.value("error").toString() == "There is nothing to extract: the recording stopped at 00:00:20, "
						     "before this clip began at 00:00:25.");
		// 5 s of extra time at the very end: dropped, and not called missing
		e.settings.marginSec = 5;
		o = run(14000, 20000);
		CHECK(made(o, 11) && !o.value("warning").isString());
	}
}

/* why, exactly: each reason told apart */
static void testReasons()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	QDir().mkpath(dir.filePath("rec"));
	const auto rec = [&](const QString &name) {
		return dir.filePath("rec/" + name);
	};
	/* 20 s, a key frame every 2 s */
	const auto record = [&](const QString &name, const QStringList &more = {}) {
		QStringList a{"-v",
			      "error",
			      "-y",
			      "-f",
			      "lavfi",
			      "-i",
			      "testsrc2=s=320x180:r=30:d=20",
			      "-f",
			      "lavfi",
			      "-i",
			      "sine=f=440:d=20",
			      "-c:v",
			      "libx264",
			      "-preset",
			      "ultrafast",
			      "-g",
			      "60",
			      "-c:a",
			      "aac",
			      "-shortest"};
		QProcess p;
		p.start("ffmpeg", a + more << rec(name));
		CHECK(p.waitForFinished(120000) && p.exitCode() == 0);
	};
	const auto bytes = [](const QString &path) {
		QFile f(path);
		CHECK(f.open(QIODevice::ReadOnly));
		return f.readAll();
	};
	const auto write = [](const QString &path, const QByteArray &what) {
		QFile f(path);
		CHECK(f.open(QIODevice::WriteOnly | QIODevice::Truncate) && f.write(what) == what.size());
	};
	record("good.mkv");
	record("index.mp4");
	record("sound-only.mkv", {"-vn"});
	const QByteArray good = bytes(rec("good.mkv"));
	write(rec("cut.mkv"), good.left(good.size() * 55 / 100));
	QByteArray holed = good;
	for (qsizetype i = good.size() * 45 / 100; i < good.size() * 60 / 100; i++)
		holed[i] = 0;
	write(rec("hole.mkv"), holed);
	const QByteArray mp4 = bytes(rec("index.mp4"));
	write(rec("noindex.mp4"), mp4.left(mp4.size() * 70 / 100));
	write(rec("empty.mkv"), {});
	{
		/* as OBS leaves an mkv it never finished: no length in it */
		QProcess p;
		/* its Duration element (44 89, 8 bytes) becomes empty space (EC) of the same size */
		QByteArray live = good;
		const qsizetype where = live.indexOf(QByteArray("\x44\x89\x88", 3));
		CHECK(where > 0);
		live.replace(where, 11, QByteArray("\xec\x89\0\0\0\0\0\0\0\0\0", 11));
		/* and no tags or index after the last picture */
		live.truncate(live.lastIndexOf(QByteArray("\x1c\x53\xbb\x6b", 4)));
		write(rec("live-whole.mkv"), live);
		CHECK(duration(rec("live-whole.mkv")) == 0);
		write(rec("live.mkv"), live.left(live.size() * 55 / 100));
	}
	{
		/* the picture stops after 8 s, the sound goes on; and a recording with no sound there */
		QProcess p;
		p.start("ffmpeg", {"-v", "error", "-y", "-f", "lavfi", "-i", "testsrc2=s=320x180:r=30:d=8", "-f",
				   "lavfi", "-i", "sine=f=440:d=20", "-c:v", "libx264", "-preset", "ultrafast", "-c:a",
				   "aac", rec("short-picture.mkv")});
		CHECK(p.waitForFinished(60000) && p.exitCode() == 0);
		p.start("ffmpeg", {"-v", "error", "-y", "-f", "lavfi", "-i", "testsrc2=s=320x180:r=30:d=20", "-f",
				   "lavfi", "-i", "sine=f=440:d=8", "-c:v", "libx264", "-preset", "ultrafast", "-c:a",
				   "aac", rec("short-sound.mkv")});
		CHECK(p.waitForFinished(60000) && p.exitCode() == 0);
	}

	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.marginSec = 0;
	s.save();
	BoothLists booth;
	booth.load();
	QString recording = "good.mkv";
	booth.resolve = [&](const QString &f) {
		return rec(f == "2026-12-20 10-00-00.mkv" ? recording : f);
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	CutterEngine e;
	e.pieceSec = 4;
	e.probeRetryMs = 200;
	QJsonObject out;
	int n = 0;
	const auto st = [](const QString &id) {
		return BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
	};
	const auto view = [&](const QString &id) {
		for (const QJsonValue &j : booth.jobs())
			if (j.toObject().value("id").toString() == id)
				return j.toObject();
		return QJsonObject();
	};
	const auto ask = [&](const QString &name, int from, int to, const QJsonArray &skips = {},
			     const QString &kind = {}) {
		recording = name;
		const QString clip = QString("w%1").arg(++n);
		CHECK(booth.request("2026-12-20 10-00-00.mkv", ctl, clip,
				    QJsonObject{{"id", clip}, {"from", from}, {"to", to}, {"skips", skips}}, &out, kind)
			      .isEmpty());
		return out.value("job").toObject().value("id").toString();
	};
	const auto finish = [&](const QString &id) {
		waitFor(
			[&] {
				e.tick();
				const QString is = st(id).value("state").toString();
				return is == "done" || is == "failed" || is == "missing";
			},
			90000);
		return st(id);
	};
	const auto run = [&](const QString &name, int from, int to, const QJsonArray &skips = {}) {
		return finish(ask(name, from, to, skips));
	};
	static const QRegularExpression unfit("(?i)ffmpeg|ffprobe|matroska|webm|moov|codec|invalid data|"
					      "[a-z]:\\\\|\\\\\\\\|(^|[\\s\"'(])/[^\\s]+/");
	/* what a phone will show as it stands */
	const auto says = [&](const QJsonObject &o, const char *code, const QString &words) {
		const QString error = o.value("error").toString();
		const bool right = o.value("errorCode").toString() == code && error.contains(words) &&
				   error.size() < 300 && !unfit.match(error).hasMatch();
		std::printf("  %s: %s\n", qPrintable(o.value("errorCode").toString()), qPrintable(error));
		if (!right)
			std::printf("  (detail: %s)\n", qPrintable(o.value("detail").toString()));
		return right;
	};
	const auto length = [](const QJsonObject &o) {
		return duration(o.value("output").toString());
	};

	for (const bool exact : {true, false}) {
		e.settings.exact = exact;
		const double extra = exact ? 0.6 : 3.0;
		// cut off by truncating: it still states 20 s, its packets say 11
		QJsonObject o = run("cut.mkv", 6000, 16000);
		CHECK(o.value("state").toString() == "done" && length(o) > 4.4 && length(o) < 5.6 + extra);
		CHECK(o.value("warning").toString().contains("the recording stops at 00:00:11."));
		CHECK(o.value("missing").toArray().size() == 1);
		// never finished: it states no length
		o = run("live.mkv", 6000, 16000);
		CHECK(o.value("state").toString() == "done" && length(o) > 4.4 && length(o) < 5.6 + extra);
		CHECK(o.value("warning").toString().contains("the recording stops at 00:00:11."));
		o = run("live.mkv", 15000, 18000);
		CHECK(says(o, "nothing_captured",
			   "the recording stops at 00:00:11, before this clip began at 00:00:15."));
		// damaged in the middle: made from what there is, and said
		CHECK(!run("hole.mkv", 1000, 7000).value("warning").isString());
		CHECK(!run("hole.mkv", 15000, 19000).value("warning").isString());
		o = run("hole.mkv", 4000, 18000);
		/* a fast copy takes the damaged frames as they are */
		CHECK(o.value("state").toString() == "done" && (!exact || decodes(o.value("output").toString())));
		CHECK(o.value("warning").toString().contains("the recording has a gap between 00:00:0"));
		CHECK(o.value("missing").toArray().size() == 1);
		std::printf("  hole: %s\n", qPrintable(o.value("warning").toString()));
	}
	e.settings.exact = true;

	// no picture, or no sound, for part of the clip: made, and said
	for (const bool exact : {true, false}) {
		e.settings.exact = exact;
		for (const char *name : {"short-picture.mkv", "short-sound.mkv"}) {
			const QJsonObject o = run(name, 4000, 15000);
			CHECK(o.value("state").toString() == "done");
			CHECK(o.value("warning").toString().contains(
				QString("has no %1: the recording has none between 00:00:")
					.arg(QString(name).contains("sound") ? "sound" : "picture")));
			std::printf("  %s: %s\n", name, qPrintable(o.value("warning").toString()));
		}
		/* none of it left: no video */
		CHECK(says(run("short-picture.mkv", 12000, 16000), "recording_no_picture",
			   "The recording has no picture between 00:00:12 and 00:00:16."));
	}
	e.settings.exact = true;

	CHECK(says(run("sound-only.mkv", 1000, 5000), "recording_no_picture", "has no picture"));

	// can't be opened
	CHECK(says(run("noindex.mp4", 1000, 5000), "recording_unfinished", "The recording was never finished"));
	CHECK(says(run("empty.mkv", 1000, 5000), "recording_empty", "empty.mkv is empty"));
	CHECK(QFile::copy(rec("good.mkv"), rec("locked.mkv")));
	QFile::setPermissions(rec("locked.mkv"), {});
	if (!QFile(rec("locked.mkv")).open(QIODevice::ReadOnly))
		CHECK(says(run("locked.mkv", 1000, 5000), "recording_locked", "isn't allowed to open"));
	else
		std::printf("  (as root: no-permission cases not run)\n");

	// not found: the file, its folder, its drive
	CHECK(says(run("gone.mkv", 1000, 5000), "recording_missing", "gone.mkv was moved, renamed or deleted"));
	{
		const QJsonObject o = run("Sunday/gone.mkv", 1000, 5000);
		CHECK(says(o, "recording_missing", "The folder with this recording is gone"));
		CHECK(!o.value("error").toString().contains("Sunday") &&
		      o.value("detail").toString().contains("Sunday"));
	}
	{
		const QString id = ask("good.mkv", 1000, 5000);
		const QString path = QDir(BoothFiles::jobs()).filePath(id + ".json");
		QJsonObject j = BoothFiles::readJson(path);
		QJsonObject src = j.value("sources").toArray().at(0).toObject();
		src["path"] = "E:/Recordings/x.mkv";
		j["sources"] = QJsonArray{src};
		BoothFiles::writeJson(path, j);
		e.driveThere = [](const QString &) {
			return false;
		};
		CHECK(says(finish(id), "recording_missing", "The drive E: with this recording isn't connected."));
	}

	// two recordings, the first cut short
	record("second.mkv");
	for (const bool exact : {true, false}) {
		e.settings.exact = exact;
		const QString id = ask("good.mkv", 14000, 23000);
		const QString path = QDir(BoothFiles::jobs()).filePath(id + ".json");
		QJsonObject j = BoothFiles::readJson(path);
		QJsonArray sources = j.value("sources").toArray();
		sources.append(QJsonObject{{"path", rec("second.mkv")}, {"from", 0}, {"to", 4000}});
		j["sources"] = sources;
		BoothFiles::writeJson(path, j);
		const QJsonObject o = finish(id);
		CHECK(o.value("state").toString() == "done" && length(o) > 9.4 && length(o) < 10.6 + (exact ? 0 : 9));
		CHECK(o.value("warning").toString() == "In all, 0:03 of this clip isn't in the video: its first "
						       "recording stopped at 00:00:20.");
		CHECK(o.value("missing").toArray().size() == 1);
		CHECK(o.value("missing").toArray().at(0).toObject().value("part").toInt(-1) == 0);
	}
	e.settings.exact = true;

	// a part for a phone's video is all there or not at all
	CHECK(says(finish(ask("good.mkv", 17000, 23000, {}, "piece")), "not_captured",
		   "The last 0:03 of this part isn't in the recording"));
	CHECK(finish(ask("good.mkv", 15000, 20000, {}, "piece")).value("state").toString() == "done");

	// missing and warning pass to the devices, survive a restart, and go on a new run
	{
		const QString id = ask("good.mkv", 17000, 23000);
		const QJsonObject o = finish(id);
		CHECK(view(id).value("warning") == o.value("warning") &&
		      view(id).value("missing").toArray().size() == 1);
		CHECK(!view(id).value("missing").toArray().at(0).toObject().contains("part"));
		CutterEngine again;
		bool told = false;
		for (const QJsonValue &v : again.jobs())
			if (v.toObject().value("id").toString() == id)
				told = v.toObject().value("warning") == o.value("warning") &&
				       v.toObject().value("missing") == o.value("missing");
		CHECK(told);
		e.retry(id);
		CHECK(!view(id).contains("warning") && !view(id).contains("missing"));
		CHECK(finish(id).value("warning") == o.value("warning"));
		/* and a copy for a phone says the same */
		BoothFiles::PhoneVideo p;
		CHECK(BoothFiles::phoneVideo(view(id), "480", "Phone", "id", &p).isEmpty());
	}
	{
		/* half made, the app restarted: the same video, the same words */
		e.pieceSec = 1;
		const QString id = ask("good.mkv", 12000, 23000);
		const QString first = QDir(BoothFiles::root()).filePath("cutter/work/" + id + "/p0001.mkv");
		{
			CutterEngine before;
			before.pieceSec = 1;
			waitFor(
				[&] {
					before.tick();
					return QFileInfo::exists(first);
				},
				60000);
		}
		const QJsonObject o = finish(id);
		CHECK(o.value("state").toString() == "done" && length(o) > 7.4 && length(o) < 8.6);
		CHECK(o.value("warning").toString().startsWith("The last 0:03"));
		e.pieceSec = 4;
	}

	// OBS is still recording it: not a failure, made once it has got there
	{
		const QByteArray live = bytes(rec("live-whole.mkv"));
		write(rec("growing.mkv"), live.left(live.size() * 55 / 100));
		booth.writeState(true, false);
		const QString id = ask("growing.mkv", 6000, 16000);
		waitFor(
			[&] {
				e.tick();
				return st(id).value("errorCode").toString() == "still_recording";
			},
			30000);
		CHECK(st(id).value("state").toString() == "waiting" && !view(id).contains("warning"));
		CHECK(says(st(id), "still_recording", "OBS is still recording"));
		write(rec("growing.mkv"), live);
		booth.writeState(true, false);
		const QJsonObject o = finish(id);
		CHECK(o.value("state").toString() == "done" && !o.value("warning").isString());
		CHECK(length(o) > 9.4 && length(o) < 10.6 && !o.value("error").isString());
		booth.writeState(false, false);
	}

	// only the clip's last half second isn't written yet: it waits for it, and nothing is missing
	{
		const double reached = 6 + length(run("live.mkv", 6000, 16000));
		const qint64 end = qint64(reached * 1000) + 600;
		const QByteArray live = bytes(rec("live-whole.mkv"));
		write(rec("growing.mkv"), live.left(live.size() * 55 / 100));
		booth.writeState(true, false);
		const QString id = ask("growing.mkv", 6000, end);
		waitFor(
			[&] {
				e.tick();
				const QJsonObject o = st(id);
				return o.value("errorCode").toString() == "still_recording" ||
				       o.value("state").toString() == "done";
			},
			30000);
		CHECK(st(id).value("errorCode").toString() == "still_recording");
		write(rec("growing.mkv"), live);
		booth.writeState(true, false);
		const QJsonObject o = finish(id);
		CHECK(o.value("state").toString() == "done" && !o.value("warning").isString());
		CHECK(std::abs(length(o) - (end - 6000) / 1000.0) < 0.15);
		booth.writeState(false, false);
	}

	// OBS records a fragmented (or hybrid) mp4: a clip already written is extracted meanwhile
	for (const bool indexed : {false, true}) {
		const QString whole = indexed ? "plain-whole.mp4" : "frag-whole.mp4";
		record(whole, indexed ? QStringList{} : QStringList{"-movflags", "+frag_keyframe+empty_moov"});
		const QString name = indexed ? "plain.mp4" : "frag.mp4";
		const QByteArray all = bytes(rec(whole));
		write(rec(name), all.left(all.size() * 85 / 100));
		booth.writeState(true, false);
		const QString id = ask(name, 2000, 8000);
		if (indexed) {
			// a plain mp4 can't be read until OBS stops: it waits and says why, never failing
			waitFor(
				[&] {
					e.tick();
					return st(id).value("errorCode").toString() == "still_recording";
				},
				30000);
			CHECK(st(id).value("state").toString() == "waiting");
			CHECK(says(st(id), "still_recording",
				   "plain MP4, which can't be read until OBS stops recording"));
			write(rec(name), all);
			booth.writeState(false, false);
		}
		const QJsonObject o = finish(id);
		CHECK(o.value("state").toString() == "done" && !o.value("warning").isString());
		CHECK(length(o) > 5.4 && length(o) < 6.6);
		booth.writeState(false, false);
	}

	// the videos can't be saved
	{
		write(dir.filePath("a-file"), "x");
		e.settings.outputDir = dir.filePath("a-file/videos");
		e.settings.save();
		CHECK(says(run("good.mkv", 1000, 5000), "save_failed", "The videos folder is gone"));
		e.settings.outputDir = dir.filePath("read-only");
		QDir().mkpath(e.settings.outputDir);
		QFile::setPermissions(e.settings.outputDir, QFile::ReadOwner | QFile::ExeOwner);
		if (!QFile(e.settings.outputDir + "/t").open(QIODevice::WriteOnly))
			CHECK(says(run("good.mkv", 1000, 5000), "save_failed",
				   "isn't allowed to save in the videos folder"));
		QFile::setPermissions(e.settings.outputDir, QFile::ReadOwner | QFile::WriteOwner | QFile::ExeOwner);
		const QString before = QDir::currentPath();
		CHECK(QDir::setCurrent(d.path()));
		write(dir.filePath("E:"), "not a folder");
		e.settings.outputDir = "E:/Videos";
		e.driveThere = [](const QString &) {
			return false;
		};
		CHECK(says(run("good.mkv", 1000, 5000), "save_failed", "The drive E: that videos are saved on"));
		CHECK(QDir::setCurrent(before));
		e.settings.outputDir = dir.filePath("videos");
		e.settings.save();
	}

	// no room: how much is needed and free
	{
		const auto real = e.freeBytes;
		e.freeBytes = [](const QString &) {
			return 1LL << 29;
		};
		const QString id = ask("good.mkv", 1000, 5000);
		waitFor(
			[&] {
				e.tick();
				return st(id).value("errorCode").toString() == "disk_full";
			},
			30000);
		CHECK(says(st(id), "disk_full", "GB free and there is 0.5 GB") ||
		      says(st(id), "disk_full", "GB free and there is 0.5 GB"));
		e.cancel(id);
		e.freeBytes = real;
		const auto total = e.totalBytes;
		e.totalBytes = [](const QString &) {
			return 50LL << 20;
		};
		CHECK(says(run("good.mkv", 1000, 5000), "disk_full", "even when it's empty (0.1 GB)"));
		e.totalBytes = total;
	}
}

/* when the white flash is seen (by its time) and the beep heard (by counting samples, as a player
 * that pays no heed to gaps in the sound would) */
static std::pair<double, double> flashAndBeep(const QString &video)
{
	QProcess p;
	p.start("ffmpeg", {"-v", "info", "-i", video, "-vf", "signalstats,metadata=print:key=lavfi.signalstats.YAVG",
			   "-an", "-f", "null", "-"});
	p.waitForFinished(60000);
	double flash = -1, at = -1, beep = -1;
	static const QRegularExpression time("pts_time:([0-9.]+)"), light("YAVG=([0-9.]+)");
	for (const QByteArray &line : p.readAllStandardError().split('\n')) {
		const QString text = QString::fromUtf8(line);
		if (const auto m = time.match(text); m.hasMatch())
			at = m.captured(1).toDouble();
		if (const auto m = light.match(text); m.hasMatch() && m.captured(1).toDouble() > 200 && flash < 0)
			flash = at;
	}
	p.start("ffmpeg", {"-v", "error", "-i", video, "-vn", "-ac", "1", "-ar", "48000", "-f", "s16le", "-"});
	p.waitForFinished(60000);
	const QByteArray pcm = p.readAllStandardOutput();
	const auto *samples = reinterpret_cast<const qint16 *>(pcm.constData());
	for (qsizetype i = 0; i < pcm.size() / 2; i++)
		if (std::abs(samples[i]) > 16000) {
			beep = i / 48000.0;
			break;
		}
	return {flash, beep};
}

/* a lagging OBS leaves gaps: the video is made, sound and picture stay together */
static void testGaps()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	const auto record = [&](const QString &name, const QString &vf, const QString &af) {
		QStringList a{
			"-v",
			"error",
			"-y",
			"-f",
			"lavfi",
			"-i",
			"testsrc2=s=320x180:r=30:d=40,drawbox=c=white:t=fill:enable='between(t,30,30.2)'",
			"-f",
			"lavfi",
			"-i",
			"aevalsrc='if(between(t,30,30.2),0.9*sin(2*PI*1000*t),0.05*sin(2*PI*200*t))':d=40:s=48000"};
		if (!vf.isEmpty())
			a << "-vf" << vf;
		if (!af.isEmpty())
			a << "-af" << af;
		a << "-fps_mode" << "passthrough" << "-c:v" << "libx264" << "-preset" << "ultrafast" << "-g" << "60"
		  << "-pix_fmt" << "yuv420p" << "-c:a" << "aac" << dir.filePath(name);
		QProcess p;
		p.start("ffmpeg", a);
		CHECK(p.waitForFinished(120000) && p.exitCode() == 0);
	};
	const auto without = [](const char *filter, int from, int to) {
		return QString("%1='not(between(t,%2,%3))'").arg(filter).arg(from).arg(to);
	};
	record("gap.mkv", without("select", 12, 17), without("aselect", 12, 17));
	record("picture.mkv", without("select", 12, 17), {});
	record("sound.mkv", {}, without("aselect", 12, 17));
	record("long.mkv", without("select", 8, 23), without("aselect", 8, 23));
	record("two.mkv", without("select", 9, 12) + ",select='not(between(t,20,23))'",
	       without("aselect", 9, 12) + ",aselect='not(between(t,20,23))'");

	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.marginSec = 0.5;
	s.save();
	BoothLists booth;
	booth.load();
	QString recording;
	booth.resolve = [&](const QString &) {
		return dir.filePath(recording);
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	CutterEngine e;
	QJsonObject out;
	int n = 0;
	const auto run = [&](const QString &name, int from, int to, const QString &kind = {}) {
		recording = name;
		const QString clip = QString("g%1").arg(++n);
		CHECK(booth.request("2026-12-20 10-00-00.mkv", ctl, clip,
				    QJsonObject{{"id", clip}, {"from", from}, {"to", to}}, &out, kind)
			      .isEmpty());
		const QString id = out.value("job").toObject().value("id").toString();
		QJsonObject st;
		waitFor(
			[&] {
				e.tick();
				st = BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
				const QString is = st.value("state").toString();
				return is == "done" || is == "failed" || is == "missing";
			},
			90000);
		return st;
	};
	for (const bool exact : {true, false}) {
		e.settings.exact = exact;
		for (const char *name : {"gap.mkv", "picture.mkv", "sound.mkv", "long.mkv", "two.mkv"}) {
			const QJsonObject o = run(name, 4000, 36000);
			const QString video = o.value("output").toString(), said = o.value("warning").toString();
			const auto av = flashAndBeep(video);
			std::printf("  %s %s: %.2f s, flash %.3f beep %.3f; %s%s\n", exact ? "exact" : "fast", name,
				    duration(video), av.first, av.second, qPrintable(said),
				    qPrintable(o.value("error").toString()));
			CHECK(o.value("state").toString() == "done" && decodes(video));
			CHECK(av.first > 0 && std::abs(av.first - av.second) < 0.1);
			const QString which(name);
			if (which == "gap.mkv")
				CHECK(said == "0:05 of this clip isn't in the video: the recording has a gap between "
					      "00:00:12 and 00:00:17.");
			if (which == "long.mkv") /* a whole piece with nothing in it */
				CHECK(said.startsWith("0:15 of this clip isn't in the video"));
			if (which == "two.mkv")
				CHECK(said == "In all, 0:06 of this clip isn't in the video: the recording has 2 gaps "
					      "between 00:00:09 and 00:00:23.");
		}
		// it ends inside a gap, and the recording goes on: a gap, not the recording's end
		CHECK(run("long.mkv", 4000, 15000).value("warning").toString().contains("has a gap between"));
		// the whole clip in a gap: nothing usable
		QJsonObject o = run("long.mkv", 10000, 20000);
		CHECK(o.value("errorCode").toString() == "nothing_captured");
		std::printf("  %s\n", qPrintable(o.value("error").toString()));
		CHECK(o.value("error").toString() == "There is nothing to extract: the recording has a gap where this "
						     "clip is, from 00:00:10 to 00:00:20.");
		// begins in one, ends in one
		o = run("long.mkv", 15000, 32000);
		CHECK(o.value("state").toString() == "done" && o.value("warning").isString());
		const auto av = flashAndBeep(o.value("output").toString());
		CHECK(av.first > 0 && std::abs(av.first - av.second) < 0.1);
	}

	// holes in the sound alone, the picture going on: one long, or many small ones that add up
	const auto missed = [](const QList<double> &at, double length) {
		QStringList when;
		for (const double t : at)
			when << QString("between(t,%1,%2)").arg(t).arg(t + length);
		return QString("aselect='not(%1)'").arg(when.join('+'));
	};
	record("small.mkv", {}, missed({8, 11, 16, 19, 24}, 0.25));
	record("tiny.mkv", {}, missed({8, 11, 16, 19, 24}, 0.09));
	record("lead.mkv", {}, missed({2.3, 2.9}, 0.25)); /* in the frames a fast copy leads in with */
	for (const bool exact : {true, false}) {
		e.settings.exact = exact;
		for (const double length : {10.0, 100.0}) {
			e.pieceSec = length;
			for (const char *name : {"sound.mkv", "small.mkv", "tiny.mkv", "lead.mkv"}) {
				const QJsonObject o = run(name, 4000, 36000);
				const auto av = flashAndBeep(o.value("output").toString());
				std::printf("  %s %s, pieces of %.0f s: sound off by %+.3f s\n",
					    exact ? "exact" : "fast", name, length, av.second - av.first);
				CHECK(o.value("state").toString() == "done");
				CHECK(av.first > 0 && std::abs(av.first - av.second) < 0.1);
			}
		}
		e.pieceSec = 10;
	}
	e.settings.exact = true;

	// gaps in two recordings: their times are each file's own, so no "between" across them
	{
		recording = "gap.mkv";
		CHECK(booth.request("2026-12-20 10-00-00.mkv", ctl, "two-files",
				    QJsonObject{{"id", "two-files"}, {"from", 4000}, {"to", 20000}}, &out)
			      .isEmpty());
		const QString id = out.value("job").toObject().value("id").toString();
		const QString path = QDir(BoothFiles::jobs()).filePath(id + ".json");
		QJsonObject j = BoothFiles::readJson(path);
		QJsonArray sources = j.value("sources").toArray();
		sources.append(QJsonObject{{"path", dir.filePath("two.mkv")}, {"from", 15000}, {"to", 30000}});
		j["sources"] = sources;
		BoothFiles::writeJson(path, j);
		QJsonObject st;
		waitFor(
			[&] {
				e.tick();
				st = BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
				return st.value("state").toString() == "done" ||
				       st.value("state").toString() == "failed";
			},
			90000);
		CHECK(st.value("warning").toString() ==
		      "In all, 0:08 of this clip isn't in the video: its recordings have 2 gaps.");
		CHECK(st.value("missing").toArray().size() == 2);
	}
	// 4: a job another one replaces is not in the PC app's list, even while its file is still there
	{
		const QDir jobs(BoothFiles::jobs());
		BoothFiles::writeJson(jobs.filePath("was.json"), QJsonObject{{"id", "was"}});
		BoothFiles::writeJson(jobs.filePath("is.json"), QJsonObject{{"id", "is"}, {"replaces", "was"}});
		int old = 0, fresh = 0;
		for (const QJsonValue &v : e.jobs()) {
			old += v.toObject().value("id").toString() == "was";
			fresh += v.toObject().value("id").toString() == "is";
		}
		CHECK(old == 0 && fresh == 1);
		QFile::remove(jobs.filePath("was.json"));
		QFile::remove(jobs.filePath("is.json"));
	}
	// 5: the order the plugin wrote stays when the app saves anything else
	{
		const QString file = CutterSettings::path();
		CutterSettings mine = CutterSettings::load();
		mine.order = QStringList{"a", "old"};
		mine.save(true);
		QJsonObject o = BoothFiles::readJson(file);
		o["order"] = QJsonArray{"a", "new"}; /* as createJob does */
		BoothFiles::writeJson(file, o);
		mine.pausedAll = false;
		mine.save();
		CHECK(CutterSettings::load().order == (QStringList{"a", "new"}));
		mine.order = QStringList{"new", "a"};
		mine.save(true); /* the person moved one */
		CHECK(CutterSettings::load().order == (QStringList{"new", "a"}));
	}
}

/* OBS still writing, pausing or hung; sound past the picture; a few other corners */
static void testLive()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	const auto ffmpeg = [](const QStringList &args) {
		QProcess p;
		p.start("ffmpeg", QStringList{"-v", "error", "-y"} + args);
		CHECK(p.waitForFinished(120000) && p.exitCode() == 0);
	};
	const auto record = [&](const QString &name, int picture, int sound, const QStringList &more = {}) {
		ffmpeg(QStringList{"-f", "lavfi", "-i", QString("testsrc2=s=320x180:r=30:d=%1").arg(picture), "-f",
				   "lavfi", "-i", QString("sine=f=440:d=%1").arg(sound), "-c:v", "libx264", "-preset",
				   "ultrafast", "-g", "60", "-pix_fmt", "yuv420p", "-c:a", "aac"} +
			       more
		       << dir.filePath(name));
	};
	const auto bytes = [&](const QString &name) {
		QFile f(dir.filePath(name));
		CHECK(f.open(QIODevice::ReadOnly));
		return f.readAll();
	};
	const auto write = [&](const QString &name, const QByteArray &what) {
		QFile f(dir.filePath(name));
		CHECK(f.open(QIODevice::WriteOnly | QIODevice::Truncate) && f.write(what) == what.size());
	};
	record("full.mkv", 20, 20);
	/* as OBS leaves it while recording: no length, no index; and only the first 11 s of it */
	QByteArray live = bytes("full.mkv");
	const qsizetype where = live.indexOf(QByteArray("\x44\x89\x88", 3));
	CHECK(where > 0);
	live.replace(where, 11, QByteArray("\xec\x89\0\0\0\0\0\0\0\0\0", 11));
	live.truncate(live.lastIndexOf(QByteArray("\x1c\x53\xbb\x6b", 4)));
	write("full.mkv", live);
	const QByteArray part = live.left(live.size() * 55 / 100);

	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.marginSec = 0;
	s.save();
	BoothLists booth;
	booth.load();
	QString recording = "growing.mkv";
	booth.resolve = [&](const QString &) {
		return dir.filePath(recording);
	};
	BoothActor ctl{"booth-phone-0000001", "Booth", true};
	Wrapped w(d.path());
	CutterEngine e;
	e.ffmpeg = w.script;
	e.ffprobe = w.probe();
	e.probeRetryMs = 150;
	e.stallMs = 2000;
	QJsonObject out;
	int n = 0;
	const auto st = [](const QString &id) {
		return BoothFiles::readJson(QDir(BoothFiles::status()).filePath(id + ".json"));
	};
	const auto ask = [&](const QString &name, int from, int to) {
		recording = name;
		const QString clip = QString("l%1").arg(++n);
		CHECK(booth.request("2026-12-20 10-00-00.mkv", ctl, clip,
				    QJsonObject{{"id", clip}, {"from", from}, {"to", to}}, &out)
			      .isEmpty());
		return out.value("job").toObject().value("id").toString();
	};
	const auto over = [&](const QString &id) {
		const QString is = st(id).value("state").toString();
		return is == "done" || is == "failed" || is == "missing";
	};
	std::optional<bool> paused = false;
	bool recordingNow = true;
	/* runs for [ms], the plugin saying its piece; true once [id] is over */
	const auto during = [&](const QString &id, int ms) {
		return waitFor(
			[&] {
				booth.writeState(recordingNow, false, paused);
				e.tick();
				return over(id);
			},
			ms);
	};
	const auto made = [&](const QString &id, double want) {
		const QString video = st(id).value("output").toString();
		const double got = video.isEmpty() ? 0 : duration(video);
		if (std::abs(got - want) > 0.8)
			std::printf("  wanted %.1f, got %.1f: %s\n", want, got,
				    QJsonDocument(st(id)).toJson(QJsonDocument::Compact).constData());
		return std::abs(got - want) <= 0.8;
	};

	// OBS stops between a cut and the end of the job: the piece is cut again, nothing is lost
	recordingNow = false;
	write("growing.mkv", part);
	w.set("grow");
	QString id = ask("growing.mkv", 6000, 16000);
	CHECK(during(id, 60000) && made(id, 10));
	CHECK(!st(id).value("warning").isString());

	// and between reading a stated length and using it
	record("short.mkv", 20, 20);
	record("with.mkv", 30, 30);
	w.set("swap", dir.filePath("short.mkv"));
	id = ask("short.mkv", 15000, 28000);
	CHECK(during(id, 60000) && made(id, 13));
	CHECK(!st(id).value("warning").isString());

	// paused long before the clip's end: waited out, and another video is made meanwhile
	recordingNow = true;
	paused = true;
	write("growing.mkv", part);
	id = ask("growing.mkv", 6000, 40000);
	CHECK(!during(id, 5000));
	CHECK(st(id).value("state").toString() == "waiting" &&
	      st(id).value("error").toString().startsWith("OBS's recording is paused"));
	const QString other = ask("short.mkv", 1000, 4000);
	CHECK(during(other, 60000) && st(other).value("state").toString() == "done");
	CHECK(!over(id));
	// recording again, but nothing is written: given up on after a while
	paused = false;
	CHECK(during(id, 30000) && made(id, 5));
	CHECK(st(id).value("warning").toString().contains("the recording stops at 00:00:11."));

	// only its last seconds unwritten: paused, made at once
	paused = true;
	write("growing.mkv", part);
	e.stallMs = 60000;
	id = ask("growing.mkv", 6000, 16000);
	CHECK(during(id, 30000) && made(id, 5) && st(id).value("warning").isString());
	// recording: it waits, then gives up
	paused = false;
	e.stallMs = 3000;
	write("growing.mkv", part);
	id = ask("growing.mkv", 6000, 16000);
	CHECK(!during(id, 1500));
	CHECK(during(id, 30000) && made(id, 5));

	// a plugin that doesn't say whether it is paused: a clip still being recorded waits
	paused.reset();
	e.stallMs = 500;
	write("growing.mkv", part);
	id = ask("growing.mkv", 6000, 40000);
	CHECK(!during(id, 4000));
	recordingNow = false;
	CHECK(during(id, 30000) && made(id, 5));

	// sound that runs on past the picture, as some recordings end
	record("tail.mkv", 20, 24);
	for (const bool exact : {true, false}) {
		e.settings.exact = exact;
		for (const int from : {12000, 15000}) {
			id = ask("tail.mkv", from, 23000);
			CHECK(during(id, 60000) && st(id).value("state").toString() == "done");
		}
	}
	// wholly in that tail: a fast copy holds the last picture, as before
	id = ask("tail.mkv", 21000, 23500);
	CHECK(during(id, 60000) && st(id).value("state").toString() == "done");
	std::printf("  tail: %s\n", qPrintable(st(id).value("warning").toString()));
	e.settings.exact = true;

	// room is reckoned from the length the file states, also when less of it can be read
	{
		record("big.mkv", 20, 20,
		       {"-b:v", "20M", "-minrate", "20M", "-maxrate", "20M", "-bufsize", "20M", "-x264-params",
			"nal-hrd=cbr"});
		const QByteArray big = bytes("big.mkv");
		write("cut-big.mkv", big.left(big.size() / 2));
		const auto real = e.freeBytes;
		e.freeBytes = [](const QString &) {
			return 1LL << 20;
		};
		e.settings.exact = false;
		id = ask("cut-big.mkv", 1000, 9000);
		CHECK(waitFor(
			[&] {
				e.tick();
				return st(id).value("errorCode").toString() == "disk_full";
			},
			30000));
		const double rate = double(big.size() / 2) / duration(dir.filePath("cut-big.mkv"));
		const qint64 want = (qint64(8 * rate * 1.2 * 2) + 200LL * 1024 * 1024) >> 20;
		CHECK(st(id).value("detail").toString().startsWith(QString("%1 MB needed").arg(want)));
		e.cancel(id);
		e.freeBytes = real;
		e.settings.exact = true;
	}

	// a run that writes nothing leaves a file called "-" alone when it is stopped
	{
		const QString before = QDir::currentPath();
		CHECK(QDir::setCurrent(d.path()));
		write("-", "keep");
		w.set("no-picture-made");
		w.set("slow-null");
		w.set("runs.txt");
		id = ask("short.mkv", 1000, 4000);
		CHECK(waitFor(
			[&] {
				e.tick();
				QProcess *p = nullptr;
				for (QProcess *c : e.findChildren<QProcess *>())
					if (c->arguments().contains("null") && c->state() == QProcess::Running)
						p = c;
				return p != nullptr;
			},
			30000));
		e.cancel(id);
		waitFor([] { return false; }, 1000);
		CHECK(QFileInfo::exists(dir.filePath("-")));
		w.clear("no-picture-made");
		w.clear("slow-null");
		CHECK(QDir::setCurrent(before));
	}
}

/* kept waveforms (peaks.hpp) and finding a finished video that moved */
static void testKept()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.filePath("booth"));
	const QString rec = d.filePath("rec.mkv");
	auto write = [](const QString &path, const QByteArray &bytes) {
		QDir().mkpath(QFileInfo(path).absolutePath());
		QFile f(path);
		if (f.open(QIODevice::WriteOnly))
			f.write(bytes);
	};
	write(rec, "one");
	const QString key = Peaks::key(rec);
	CHECK(!key.isEmpty() && Peaks::key(d.filePath("none.mkv")).isEmpty());
	Outline o;
	for (int i = 0; i < 1000; i++)
		o.peaks << float(i % 100) / 128.f;
	Outline got;
	CHECK(!Peaks::load(key, 0, 10000, &got));
	Peaks::save(key, Peaks::kWhole, o);
	CHECK(Peaks::load(key, 0, Peaks::kWhole, &got) && got.peaks == o.peaks);
	// part of what is kept is cut from it
	CHECK(Peaks::load(key, 2000, 3000, &got) && got.startMs == 2000 && got.peaks == o.peaks.mid(200, 100));
	// past the end of the sound: what there is
	CHECK(Peaks::load(key, 9000, 60000, &got) && got.peaks.size() == 100);
	// a recording that changed is another one
	write(rec, "longer now");
	CHECK(Peaks::key(rec) != key);
	// a damaged file is refused and goes, so it is made again
	const QDir dir(Peaks::folder());
	const QString name = dir.entryList({"*.pk"}, QDir::Files).value(0);
	write(dir.filePath(name), "OBSDPK1\nrubbish that is long enough to be read");
	CHECK(!Peaks::load(key, 0, 10000, &got) && !QFileInfo::exists(dir.filePath(name)));
	// past the limit the oldest go first
	Peaks::save("aaaa", 10000, o);
	{
		QFile f(dir.filePath("aaaa_0_10000.pk"));
		CHECK(f.open(QIODevice::ReadWrite));
		f.setFileTime(QDateTime::currentDateTime().addDays(-2), QFileDevice::FileModificationTime);
	}
	Peaks::save("bbbb", 10000, o, 3000);
	CHECK(dir.entryList({"*.pk"}, QDir::Files) == QStringList{"bbbb_0_10000.pk"});

	// a finished video that moved
	CutterEngine e;
	e.settings.outputDir = d.filePath("OBS Director");
	e.drives = [&d] {
		return QStringList{d.filePath("F") + "/"};
	};
	const QString was = d.filePath("old/2026-12-20/talk.mp4");
	QJsonObject job{{"id", "v1"}, {"output", was}};
	BoothFiles::writeJson(BoothFiles::jobs() + "/v1.json", job);
	BoothFiles::writeJson(BoothFiles::status() + "/v1.json",
			      QJsonObject{{"output", was}, {"video", QJsonObject{{"bytes", 5}}}});
	CHECK(e.locateVideo(job).isEmpty());
	const QString moved = d.filePath("OBS Director/2026-12-20/talk.mp4");
	write(moved, "other size");
	CHECK(e.locateVideo(job).isEmpty());
	write(moved, "video");
	CHECK(e.locateVideo(job) == moved);
	// another job's video under that name isn't taken
	BoothFiles::writeJson(BoothFiles::jobs() + "/v2.json", QJsonObject{{"id", "v2"}});
	BoothFiles::writeJson(BoothFiles::status() + "/v2.json", QJsonObject{{"output", moved}});
	CHECK(e.locateVideo(job).isEmpty());
	QFile::remove(BoothFiles::jobs() + "/v2.json");
	// a drive letter that changed
	QFile::remove(moved);
	const QString onE = "E:/Videos/talk.mp4";
	const QString onF = d.filePath("F/Videos/talk.mp4");
	write(onF, "video");
	job["output"] = onE;
	CHECK(e.locateVideo(job) == onF);
	BoothFiles::setRoot(QString());
}

/* the order a phone gives (video.order) is the order the engine makes them in */
static void testOrder()
{
	QTemporaryDir d;
	BoothFiles::setRoot(d.path());
	const QDir dir(d.path());
	const QString file = "2026-12-20 10-00-00.mkv";
	CHECK(make(dir.filePath(file), "320x180", "30", 12));
	BoothLists booth;
	booth.load();
	booth.resolve = [&](const QString &) {
		return dir.filePath(file);
	};
	const BoothActor ctl{"booth-phone-0000001", "Booth", true};
	QJsonObject out;
	const auto ask = [&](const QString &clip) {
		CHECK(booth.request(file, ctl, clip,
				    QJsonObject{{"id", clip}, {"from", 2000}, {"to", 4000}, {"title", clip}}, &out)
			      .isEmpty());
		waitFor([] { return false; }, 3); /* each older than the next */
		return out.value("job").toObject().value("id").toString();
	};
	const QString a = ask("a"), b = ask("b"), c = ask("c");
	const auto set = [&](const QStringList &ids) {
		return booth.setOrder(ctl, QJsonArray::fromStringList(ids), &out);
	};
	const auto ids = [](const CutterEngine &e) {
		QStringList list;
		for (const QJsonValue &v : e.jobs())
			list << v.toObject().value("id").toString();
		return list;
	};

	// no settings file yet: the order alone, and the app's usual defaults beside it
	CHECK(set({c, b, a}).isEmpty());
	CutterSettings s = CutterSettings::load();
	const CutterSettings usual;
	CHECK(s.order == (QStringList{c, b, a}));
	CHECK(s.exact == usual.exact && s.marginSec == usual.marginSec && s.startWhen == usual.startWhen);
	CHECK(s.startWithWindows && s.useGpu && s.pauseWhileStreaming && s.phoneMessages && !s.pausedAll);

	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.marginSec = 0;
	s.save();
	CHECK(CutterSettings::load().order == (QStringList{c, b, a}));

	CutterEngine e;
	e.pieceSec = 2;
	QStringList made;
	QObject::connect(&e, &CutterEngine::finished, [&](const QJsonObject &j) { made << j.value("id").toString(); });
	CHECK(ids(e) == (QStringList{c, b, a}));
	// c is being made: a new order leaves it alone, and decides which one comes next
	e.tick();
	CHECK(e.currentJob() == c);
	const auto cutting = [&] {
		return BoothFiles::readJson(QDir(BoothFiles::status()).filePath(c + ".json"))
			       .value("state")
			       .toString() == "cutting";
	};
	CHECK(waitFor(cutting, 30000)); /* its status says so: the recording has been looked at */
	CHECK(set({a, c, b}).isEmpty());
	CHECK(CutterSettings::load().order == (QStringList{c, a, b}));
	CHECK(e.currentJob() == c);
	// the app saving its own settings after that keeps the phone's order
	e.settings.save();
	CHECK(CutterSettings::load().order == (QStringList{c, a, b}));
	CHECK(waitFor(
		[&] {
			e.tick();
			return made.size() == 3;
		},
		90000));
	CHECK(made == (QStringList{c, a, b}));

	// a drag in the app after a phone's order starts from it, and a phone's after that from the app's
	const QString f = ask("f"), g = ask("g"), h = ask("h");
	CHECK(set({h, g, f}).isEmpty());
	e.setPausedAll(true);
	e.moveJob(f, -2);
	CHECK(CutterSettings::load().order == (QStringList{c, a, b, f, h, g}));
	CHECK(set({g, f}).isEmpty());
	CHECK(CutterSettings::load().order == (QStringList{c, a, b, g, h, f}));

	// a row dragged in the app while a phone moves videos: it lands where it was dropped, as things now stand
	{
		const QString w = ask("w"), x = ask("x"), y = ask("y"), z = ask("z");
		const auto four = [&] {
			QStringList list;
			for (const QString &id : ids(e))
				if (id == w || id == x || id == y || id == z)
					list << id;
			return list;
		};
		const auto phone = [&] {
			CHECK(set({w, x, y, z}).isEmpty());
			CHECK(set({y, w, x, z}).isEmpty()); /* y first, while the row is held */
		};
		phone();
		e.moveJobTo(x, y, z); /* x let go just below y, above z */
		CHECK(four() == (QStringList{y, x, w, z}));
		phone();
		e.moveJobTo(y, z, QString()); /* let go below them all: last */
		CHECK(four() == (QStringList{w, x, z, y}));
		phone();
		e.moveJobTo(z, QString(), y); /* let go at the top */
		CHECK(four() == (QStringList{z, y, w, x}));
		phone();
		e.moveJobTo(x, "gone", z); /* the row above went meanwhile: before the one below */
		CHECK(four() == (QStringList{y, w, x, z}));
		for (const QString &id : {w, x, y, z})
			QFile::remove(QDir(BoothFiles::jobs()).filePath(id + ".json"));
	}

	// the app's own saves wait for the lock, and go ahead all the same if it stays held
	{
		QLockFile lock(BoothFiles::settingsLock());
		CHECK(lock.tryLock(0));
		e.settings.marginSec = 1.5;
		QElapsedTimer t;
		t.start();
		e.settings.save();
		CHECK(t.elapsed() >= 400);
		CHECK(CutterSettings::load().marginSec == 1.5);
		t.restart();
		e.moveJob(f, -1);
		CHECK(t.elapsed() >= 400);
		CHECK(CutterSettings::load().order == (QStringList{c, a, b, g, f, h}));
	}
}

int main(int argc, char **argv)
{
	QCoreApplication app(argc, argv);
	if (argc > 1 && QByteArray(argv[1]) == "ends") {
		testEnds();
		testReasons();
		testGaps();
		testLive();
		return fails ? 1 : 0;
	}
	testModel();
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

	// OBS records and streams: nothing starts until the stream ends
	booth.writeState(true, true);
	CHECK(booth.request(file, ctl, "a", {}, &out).isEmpty());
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
		CHECK(e.line() == "Waiting while OBS streams. 1 video waiting.");

		// the stream ends: it starts, while OBS still records (also a job from before that says
		// "after"); stop it after two pieces, as a power cut would
		{
			const QString path = QDir(BoothFiles::jobs()).filePath(id + ".json");
			QJsonObject j = BoothFiles::readJson(path);
			j["when"] = "after";
			BoothFiles::writeJson(path, j);
		}
		booth.writeState(true, false);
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
		CHECK(booth.request(file, ctl, "a", {}, &out).isEmpty());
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
		CHECK(booth.request(file, ctl, "p", QJsonObject{{"id", "p"}, {"from", 30000}, {"to", 36000}}, &out)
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
	testEnds();
	testReasons();
	testGaps();
	testLive();
	testKept();
	testOrder();

	std::printf(fails ? "%d failed\n" : "all passed\n", fails);
	return fails ? 1 : 0;
}
