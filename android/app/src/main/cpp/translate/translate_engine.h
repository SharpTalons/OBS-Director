// Mozilla's translator (MPL-2.0) behind a few calls. Not thread safe: one thread per Engine.
#pragma once
#include <cstdint>
#include <memory>
#include <string>
#include <utility>
#include <vector>

namespace obsd {

struct Translation {
	std::string text;
	// for each word of [text]: where it starts, and where the source word it goes with starts (bytes of UTF-8)
	std::vector<std::pair<uint32_t, uint32_t>> align;
};

class Engine {
public:
	// each folder holds the unpacked model, lex and vocab files of one direction; [second] may be empty,
	// else it is from English and [first] is into English. Throws when a model can't be read.
	Engine(const std::string &first, const std::string &second);
	~Engine();
	Translation translate(const std::string &text);

private:
	struct Impl;
	std::unique_ptr<Impl> impl_;
};

} // namespace obsd
