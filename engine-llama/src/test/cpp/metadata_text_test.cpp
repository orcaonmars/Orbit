#include "../../main/cpp/metadata_text.h"
#include <cassert>
int main() {
    assert(orbit::metadataText(nullptr).empty());
    assert(orbit::metadataText("small") == "small");
    std::string text(orbit::maxText, 't');
    assert(orbit::metadataText(text.c_str()) == text);
    text.push_back('t');
    try { orbit::metadataText(text.c_str()); } catch (const std::runtime_error &e) {
        return std::string(e.what()) == "too_large" ? 0 : 1;
    }
    return 1;
}
