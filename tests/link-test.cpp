/*
OBS Director: tests for the PC app answering the phones while OBS is closed
(clip-cutter/booth-link.*), over its real sockets, with the ffmpeg and ffprobe on the PATH. It
needs TCP 4470, 4476 and 4478 free. Run by CI (.github/workflows/plugin-tests.yaml):

  for h in booth-link cutter-engine; do /usr/lib/qt6/libexec/moc clip-cutter/$h.hpp -o moc_$h.cpp; done
  /usr/lib/qt6/libexec/rcc src/web/web.qrc -name web -o qrc_web.cpp
  g++ -std=c++17 -fPIC -Isrc -Iclip-cutter $(pkg-config --cflags Qt6Network) tests/link-test.cpp \
      clip-cutter/booth-link.cpp clip-cutter/booth-web.cpp clip-cutter/cutter-engine.cpp \
      clip-cutter/booth-backup.cpp src/booth-lists.cpp moc_booth-link.cpp moc_cutter-engine.cpp qrc_web.cpp \
      $(pkg-config --libs Qt6Network) -o link-test
  ./link-test
*/
#include "booth-link.hpp"
#include "booth-lists.hpp"
#include "cutter-engine.hpp"

#include <QCoreApplication>
#include <QDir>
#include <QElapsedTimer>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QProcess>
#include <QTcpSocket>
#include <QTemporaryDir>
#include <cstdio>
#include <memory>
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); fails++; } } while (0)

/* runs the event loop until [done] or [ms] pass */
template<typename F> static bool waitFor(F done, int ms)
{
	QElapsedTimer t;
	t.start();
	while (!done()) {
		if (t.elapsed() > ms)
			return false;
		QCoreApplication::processEvents(QEventLoop::AllEvents, 50);
	}
	return true;
}

/* a phone on the control channel */
struct Phone {
	QTcpSocket sock;
	QByteArray buffer;
	QList<QJsonObject> got;
	int id = 0;

	bool connect()
	{
		sock.connectToHost(QHostAddress::LocalHost, BoothLink::kControlPort);
		/* one refused may be closed before it is seen connected */
		bool was = false;
		const auto seen = QObject::connect(&sock, &QTcpSocket::connected, [&was] { was = true; });
		const bool ok =
			waitFor([&] { return was || sock.error() == QAbstractSocket::RemoteHostClosedError; }, 3000);
		QObject::disconnect(seen);
		return ok;
	}
	bool gone() const { return sock.state() == QAbstractSocket::UnconnectedState; }
	void send(const QJsonObject &o) { sock.write(QJsonDocument(o).toJson(QJsonDocument::Compact) + "\n"); }
	/* the first message [is] says yes to; empty if none comes */
	template<typename F> QJsonObject next(F is, int ms = 30000)
	{
		QJsonObject found;
		waitFor(
			[&] {
				buffer += sock.readAll();
				for (int nl; (nl = buffer.indexOf('\n')) >= 0; buffer.remove(0, nl + 1))
					got << QJsonDocument::fromJson(buffer.left(nl)).object();
				for (int i = 0; i < got.size(); i++)
					if (is(got[i])) {
						found = got.takeAt(i);
						return true;
					}
				return false;
			},
			ms);
		return found;
	}
	QJsonObject cmd(const QString &name, const QJsonObject &args)
	{
		const int mine = ++id;
		send({{"type", "cmd"}, {"id", mine}, {"cmd", name}, {"args", args}});
		return next([&](const QJsonObject &m) { return m.value("type") == "result" && m.value("id") == mine; });
	}
	QJsonObject hello(const QString &device)
	{
		send({{"type", "hello"}, {"deviceId", device}, {"device", "Test"}});
		return next([](const QJsonObject &m) { return m.value("type") == "welcome"; });
	}
};

static QString sizeOf(const QByteArray &video, const QString &at)
{
	QFile f(at);
	if (!f.open(QIODevice::WriteOnly) || f.write(video) != video.size())
		return {};
	f.close();
	QProcess p;
	p.start("ffprobe", {"-v", "error", "-select_streams", "v:0", "-show_entries", "stream=width,height", "-of",
			    "csv=s=x:p=0", at});
	p.waitForFinished(30000);
	return QString::fromLatin1(p.readAllStandardOutput()).trimmed();
}

/* GET /video/<token>: what comes after the headers */
static QByteArray download(const QString &token)
{
	QTcpSocket s;
	s.connectToHost(QHostAddress::LocalHost, BoothLink::kWebPort);
	QByteArray all;
	s.write("GET /video/" + token.toLatin1() + " HTTP/1.1\r\nHost: localhost\r\n\r\n");
	waitFor(
		[&] {
			all += s.readAll();
			return s.state() == QAbstractSocket::UnconnectedState;
		},
		30000);
	all += s.readAll();
	return all.startsWith("HTTP/1.1 200") ? all.mid(all.indexOf("\r\n\r\n") + 4) : QByteArray();
}

int main(int argc, char **argv)
{
	QCoreApplication app(argc, argv);
	QTemporaryDir d;
	const QDir dir(d.path());
	BoothFiles::setRoot(dir.filePath("booth"));
	const QString file = "2026-12-20 10-00-00.mkv", rec = dir.filePath(file), phoneId = "booth-phone-0000001";
	QProcess mk;
	mk.start("ffmpeg", {"-hide_banner", "-loglevel", "error",   "-y",
			    "-f",           "lavfi",     "-i",      "testsrc2=s=1280x720:r=30:d=4",
			    "-f",           "lavfi",     "-i",      "sine=f=440:d=4",
			    "-c:v",         "libx264",   "-preset", "ultrafast",
			    "-pix_fmt",     "yuv420p",   "-c:a",    "aac",
			    "-shortest",    rec});
	CHECK(mk.waitForFinished(60000) && mk.exitCode() == 0);
	/* what the plugin leaves behind: the phones it let in (no "pcId", so no beacon), and a list
	 * that says where the recording is */
	BoothFiles::writeJson(QDir(BoothFiles::root()).filePath("users.json"),
			      QJsonObject{{"controller", phoneId},
					  {"devices", QJsonArray{QJsonObject{{"id", phoneId}}}}});
	BoothFiles::writeJson(QDir(BoothFiles::lists()).filePath(file + ".json"),
			      QJsonObject{{"file", file}, {"path", rec}, {"clips", QJsonArray()}});
	CutterSettings s;
	s.outputDir = dir.filePath("videos");
	s.useGpu = false;
	s.save();

	/* OBS is open, then closes normally: the app takes over after its 5 s, not after the 15 more a
	 * state takes to grow old */
	BoothLists plugin;
	plugin.writeState(false, false);
	CutterEngine engine;
	BoothLink link(&engine);
	engine.start();
	CHECK(!waitFor([&] { return link.active(); }, 1500));
	plugin.writeClosed();
	CHECK(waitFor([&] { return link.active(); }, 9000));
	if (!waitFor([&] { return link.active(); }, 20000)) { /* OBS "closed" for 5 s */
		std::printf("FAIL: the PC app didn't take over (are TCP 4476 and 4478 free?)\n");
		return 1;
	}

	Phone phone;
	CHECK(phone.connect());
	const QJsonObject welcome = phone.hello(phoneId);
	CHECK(welcome.value("videoOnce").toBool() && welcome.value("videoSizes").toBool());
	CHECK(welcome.value("videoOrder").toBool());
	CHECK(welcome.value("clipFiles").toArray() == QJsonArray({"edl", "csv", "xml", "fcpxml"}));

	// the recording's picture: not known yet, then told
	QJsonObject data = phone.cmd("list.get", {{"file", file}}).value("data").toObject();
	CHECK(data.value("file") == file && !data.contains("video"));
	data = phone.next([](const QJsonObject &m) { return m.value("event") == "list.changed"; })
		       .value("data")
		       .toObject();
	CHECK(data.value("video").toObject().value("w") == 1280 && data.value("video").toObject().value("h") == 720);

	// about 3 MB of clip list
	const QString big = "<pathurl>{{RECORDING_URL}}</pathurl>" + QString("\n<a b=\"c\"/>").repeated(280000);
	CHECK(big.size() > 3 * 1000 * 1000);
	QJsonObject r = phone.cmd("clips.write", {{"file", file}, {"edl", "e"}, {"xml", big}});
	CHECK(r.value("ok").toBool());
	QFile xml(dir.filePath("2026-12-20 10-00-00.xml"));
	CHECK(xml.open(QIODevice::ReadOnly));
	CHECK(xml.readLine().trimmed() == "<pathurl>" + BoothFiles::fileUrl(rec, true).toUtf8() + "</pathurl>");
	CHECK(xml.size() > 3 * 1000 * 1000);

	// a video, and video.fetch in each size
	r = phone.cmd("video.request", {{"file", file},
					{"clipId", "c"},
					{"when", "after"}, /* from an older phone: taken and ignored */
					{"clip", QJsonObject{{"id", "c"}, {"from", 500}, {"to", 2500}}}});
	const QString job = r.value("data").toObject().value("job").toObject().value("id").toString();
	CHECK(r.value("data").toObject().value("job").toObject().value("when").toString() == "now");
	CHECK(!job.isEmpty());
	const auto ready = [&](const QString &id) {
		return !phone.next(
				     [&](const QJsonObject &m) {
					     return m.value("event") == "video.ready" &&
						    m.value("data").toObject().value("id") == id;
				     },
				     120000)
				.isEmpty();
	};
	CHECK(ready(job));
	const struct {
		const char *quality, *size;
	} sizes[] = {
		{"full", "1280x720"}, {"original", "1280x720"}, {"1440", "1280x720"}, {"1080", "1280x720"},
		{"720", "1280x720"},  {"480", "854x480"},       {"360", "640x360"},
	};
	for (const auto &z : sizes) {
		const QJsonObject ask{{"job", job}, {"quality", z.quality}};
		data = phone.cmd("video.fetch", ask).value("data").toObject();
		if (data.value("state") == "making") {
			CHECK(ready(data.value("job").toString()));
			data = phone.cmd("video.fetch", ask).value("data").toObject();
		}
		CHECK(data.value("state") == "ready");
		const QByteArray got = download(data.value("token").toString());
		CHECK(got.size() == data.value("size").toInteger());
		CHECK(sizeOf(got, dir.filePath("got.mp4")) == z.size);
	}
	// a token is for that file: another put at its name isn't sent
	data = phone.cmd("video.fetch", {{"job", job}, {"quality", "full"}}).value("data").toObject();
	{
		QString output;
		for (const QJsonValue &v : engine.jobs())
			if (v.toObject().value("id") == job)
				output = v.toObject().value("output").toString();
		QFile f(output);
		CHECK(f.open(QIODevice::Append) && f.write("x") == 1);
	}
	CHECK(download(data.value("token").toString()).isEmpty());

	// video.order: everyone hears the new list at once, and it is written down once
	{
		engine.setPausedAll(true); /* so the videos wait */
		const auto ask = [&](const char *id) {
			const QJsonObject a = phone.cmd("video.request",
							{{"file", file},
							 {"clipId", id},
							 {"clip", QJsonObject{{"id", id}, {"from", 0}, {"to", 1000}}}});
			waitFor([] { return false; }, 5);
			return a.value("data").toObject().value("job").toObject().value("id").toString();
		};
		const QString one = ask("one"), two = ask("two");
		const auto lines = [] {
			QFile log(QDir(BoothFiles::root()).filePath("cutter/work/log.txt"));
			return log.open(QIODevice::ReadOnly)
				       ? log.readAll().count("Test changed the order of the videos")
				       : 0;
		};
		CHECK(phone.cmd("video.order", {}).value("error").toString() == "bad_order");
		CHECK(lines() == 0);
		const auto before = [](const QJsonArray &jobs, const QString &first, const QString &second) {
			int x = -1, y = -1;
			for (const QJsonValue &v : jobs) {
				const QJsonObject j = v.toObject();
				if (j.value("id") == first)
					x = j.value("order").toInt(-1);
				if (j.value("id") == second)
					y = j.value("order").toInt(-1);
			}
			return x >= 0 && y >= 0 && x < y;
		};
		r = phone.cmd("video.order", {{"ids", QJsonArray{two, one}}});
		CHECK(r.value("ok").toBool());
		CHECK(before(r.value("data").toObject().value("jobs").toArray(), two, one));
		CHECK(!phone.next(
				    [&](const QJsonObject &m) {
					    return m.value("event") == "video.jobs" &&
						   before(m.value("data").toObject().value("jobs").toArray(), two, one);
				    },
				    300)
			       .isEmpty());
		CHECK(phone.cmd("video.order", {{"ids", QJsonArray{one, two}}}).value("ok").toBool());
		CHECK(phone.cmd("video.order", {}).value("error").toString() == "bad_order");
		QFile written(QDir(BoothFiles::root()).filePath("cutter/work/log.txt"));
		CHECK(written.open(QIODevice::ReadOnly) &&
		      written.readAll().count("Test changed the order of the videos") == 1);
		/* a phone that isn't the controller */
		QJsonObject users = BoothFiles::readJson(QDir(BoothFiles::root()).filePath("users.json"));
		users["controller"] = "another-phone-000001";
		BoothFiles::writeJson(QDir(BoothFiles::root()).filePath("users.json"), users);
		CHECK(phone.cmd("video.order", {{"ids", QJsonArray{two}}}).value("error").toString() ==
		      "not_controller");
		users["controller"] = "";
		BoothFiles::writeJson(QDir(BoothFiles::root()).filePath("users.json"), users);
		CHECK(phone.cmd("video.order", {{"ids", QJsonArray{two}}}).value("error").toString() ==
		      "no_controller");
		users["controller"] = phoneId;
		BoothFiles::writeJson(QDir(BoothFiles::root()).filePath("users.json"), users);
	}

	// a phone not yet let in may send little
	{
		Phone stranger;
		CHECK(stranger.connect());
		stranger.sock.write(QByteArray(BoothFiles::kMaxNewLine + 1024, 'x'));
		const auto tooLong = [](const QJsonObject &m) {
			return m.value("type") == "error" && m.value("code") == "too_large";
		};
		CHECK(!stranger.next(tooLong, 5000).isEmpty());
		CHECK(waitFor([&] { return stranger.gone(); }, 5000));
		/* and one let in, by a message past its own limit */
		Phone talker;
		CHECK(talker.connect() && !talker.hello(phoneId).isEmpty());
		talker.sock.write(QByteArray(BoothFiles::kMaxLine + 1024, 'x') + "\n");
		CHECK(!talker.next(tooLong, 20000).isEmpty());
	}
	// and only so many of them wait at once
	{
		QList<std::shared_ptr<Phone>> strangers;
		for (int i = 0; i < 12; i++) {
			strangers << std::make_shared<Phone>();
			strangers.last()->connect(); /* one too many is closed as it arrives */
		}
		waitFor([] { return false; }, 500);
		int open = 0;
		for (const auto &p : strangers)
			open += !p->gone();
		CHECK(open == 8);
	}
	waitFor([] { return false; }, 300);
	// one let in may hold a long message, but several together only so much
	{
		QList<std::shared_ptr<Phone>> many;
		const QByteArray unfinished(11 * 1024 * 1024, 'x');
		for (int i = 0; i < 4; i++) {
			many << std::make_shared<Phone>();
			CHECK(many.last()->connect());
			CHECK(!many.last()->hello(phoneId).isEmpty());
			many.last()->sock.write(unfinished);
			waitFor([&] { return many.last()->sock.bytesToWrite() == 0; }, 10000);
			waitFor([] { return false; }, 500);
		}
		CHECK(waitFor([&] { return many[2]->gone() && many[3]->gone(); }, 5000));
		CHECK(!many[0]->gone() && !many[1]->gone());
	}
	CHECK(phone.cmd("list.get", {{"file", file}}).value("ok").toBool()); /* the others carry on */

	std::printf(fails ? "%d failed\n" : "all passed\n", fails);
	return fails ? 1 : 0;
}
