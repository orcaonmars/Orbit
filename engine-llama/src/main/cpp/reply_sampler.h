#pragma once
#include <llama.h>
#include <cstdint>
#include <memory>
#include <stdexcept>
#include <string>

namespace orbit {
using Sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>;

/**
 * Picks each word of a reply. Always taking the likeliest word makes small models repeat themselves, so words used in
 * the last 64 tokens count for less and the choice among the likeliest ones is random. The speed test has no sampler.
 */
inline Sampler replySampler(int32_t vocabulary, uint32_t seed) {
    Sampler chain(llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
    if (!chain) throw std::runtime_error("memory");
    for (auto *part : {
        llama_sampler_init_penalties(vocabulary, 64, 1.1f, 0.0f, 0.0f),
        llama_sampler_init_top_k(40),
        llama_sampler_init_top_p(0.95f, 1),
        llama_sampler_init_temp(0.7f),
        llama_sampler_init_dist(seed),
    }) {
        if (part == nullptr) throw std::runtime_error("memory");
        llama_sampler_chain_add(chain.get(), part);
    }
    return chain;
}

/** The chain's parts in order, for the device test. */
inline std::string describe(llama_sampler *chain) {
    std::string text;
    for (int i = 0; i < llama_sampler_chain_n(chain); i++) {
        if (i) text += ',';
        text += llama_sampler_name(llama_sampler_chain_get(chain, i));
    }
    return text;
}
} // namespace orbit
