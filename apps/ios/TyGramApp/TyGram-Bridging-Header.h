#ifndef TyGram_Bridging_Header_h
#define TyGram_Bridging_Header_h

#include <stdint.h>
#include <stdbool.h>

int64_t tygram_rust_rank_score(int32_t likes, int32_t replies, int32_t reposts, int64_t age_minutes, bool is_verified);
char* tygram_rust_version_c(void);
void tygram_rust_free_str(char* ptr);

#endif
