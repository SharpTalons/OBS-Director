/*
OBS Director: tests for the recording catalog (src/recording-catalog.*), which is plain Qt and
can be built and run anywhere Qt 6 is installed. Run by CI (.github/workflows/plugin-tests.yaml):

  g++ -std=c++17 -fPIC -Isrc $(pkg-config --cflags Qt6Core) tests/catalog-test.cpp \
      src/recording-catalog.cpp $(pkg-config --libs Qt6Core) -o catalog-test && ./catalog-test
*/
#include "recording-catalog.hpp"
#include <QDir>
#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <QTemporaryDir>
#include <cstdio>
static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL line %d: %s\n", __LINE__, #c); fails++; } } while (0)
int main()
{
	QTemporaryDir d;
	{ // migrate 0.9.3 recordings.json
		QFile rec(QDir(d.path()).filePath("a.mp4"));
		rec.open(QIODevice::WriteOnly);
		rec.write("x");
		rec.close();
		QFile old(QDir(d.path()).filePath("recordings.json"));
		old.open(QIODevice::WriteOnly);
		old.write(QJsonDocument(QJsonObject{{"recordings", QJsonArray{QJsonObject{{"path", rec.fileName()}},
									      QJsonObject{{"path", "/nope/b.mp4"}}}}})
				  .toJson());
		old.close();
		RecordingCatalog c;
		c.load(d.path());
		CHECK(c.find("a.mp4") != nullptr);
		CHECK(c.find("b.mp4") == nullptr);
		CHECK(QFile::exists(QDir(d.path()).filePath("catalog.json")));
	}
	{ // round trip, tokens, sync lists
		RecordingCatalog c;
		c.load(d.path());
		CatalogEntry &e = c.upsert("x.mkv", "/r/x.mkv");
		e.durationMs = 1234;
		e.endedAt = 99000;
		e.recTracks = 5;
		e.syncWanted << "phone1";
		e.aac.state = "ready";
		e.aac.path = "/r/x.m4a";
		e.aac.sha256 = "ab";
		e.aac.bytes = 10;
		e.aac.madeAt = 1000;
		const QString t = c.ensureToken(e);
		CHECK(t.size() == 32);
		CHECK(c.ensureToken(e) == t);
		CHECK(c.save());
		RecordingCatalog c2;
		c2.load(d.path());
		CatalogEntry *x = c2.find("x.mkv");
		CHECK(x && x->durationMs == 1234 && x->endedAt == 99000 && x->recTracks == 5 && x->aac.token == t &&
		      x->syncWanted == QStringList{"phone1"});
		CHECK(c2.aacPathForToken(t) == "/r/x.m4a");
		CHECK(c2.aacPathForToken("nope").isEmpty());
		QJsonObject f = c2.forDevice(*x, "phone1");
		CHECK(f.value("syncWanted").toBool() && !f.value("synced").toBool());
		CHECK(!f.contains("path") && !f.value("aac").toObject().contains("path"));
		CHECK(f.value("aac").toObject().value("token").toString() == t);
	}
	{ // retention: never a copy a phone still waits for
		RecordingCatalog c;
		c.keepDays = 7;
		CatalogEntry &a = c.upsert("a", "/a");
		a.aac.state = "ready";
		a.aac.madeAt = 1;
		CatalogEntry &b = c.upsert("b", "/b");
		b.aac.state = "ready";
		b.aac.madeAt = 1;
		b.syncWanted << "p";
		const qint64 later = 8LL * 24 * 3600 * 1000 + 2;
		auto ex = c.expired(later);
		CHECK(ex.size() == 1 && ex.first()->file == "a");
		c.find("b")->syncedBy << "p";
		CHECK(c.expired(later).size() == 2);
		CHECK(c.expired(1000).isEmpty());
		c.keepDays = 0;
		CHECK(c.expired(later * 100).isEmpty());
	}
	{ // prune keeps wanted and the newest
		RecordingCatalog c;
		CatalogEntry &w = c.upsert("wanted", "/w");
		w.syncWanted << "p";
		for (int i = 0; i < 600; i++)
			c.upsert(QString("r%1").arg(i), "/r");
		CHECK(c.find("wanted") != nullptr);
		CHECK(c.find("r599") != nullptr);
		CHECK(c.find("r0") == nullptr);
		CHECK(c.all().size() == RecordingCatalog::kMaxEntries);
	}
	CHECK(RecordingCatalog::trackForOrdinal(1, 0) == 1);
	CHECK(RecordingCatalog::trackForOrdinal(0b110, 0) == 2);
	CHECK(RecordingCatalog::trackForOrdinal(0b110, 1) == 3);
	CHECK(RecordingCatalog::trackForOrdinal(0b1, 3) == 0);
	std::printf(fails ? "%d failed\n" : "all passed\n", fails);
	return fails ? 1 : 0;
}
