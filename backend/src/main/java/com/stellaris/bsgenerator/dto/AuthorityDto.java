package com.stellaris.bsgenerator.dto;

import com.stellaris.bsgenerator.model.Authority;
import com.stellaris.bsgenerator.swap.NameSwap;
import com.stellaris.bsgenerator.swap.SwapContext;
import com.stellaris.bsgenerator.parser.LocalizationService;
import org.springframework.lang.Nullable;

public record AuthorityDto(String id, @Nullable String displayName, boolean isGestalt) {
    public static AuthorityDto from(Authority a, LocalizationService loc) {
        return from(a, SwapContext.EMPTY, loc);
    }

    /** The authority as the game shows it for this empire (Hive Mind with the Wilderness origin is Mutualistic Intelligence). */
    public static AuthorityDto from(Authority a, SwapContext ctx, LocalizationService loc) {
        String name = NameSwap.resolve(a.nameSwaps(), ctx).map(loc::getDisplayName).orElse(null);
        return new AuthorityDto(a.id(), name != null ? name : loc.getDisplayName(a.id()), a.isGestalt());
    }
}
