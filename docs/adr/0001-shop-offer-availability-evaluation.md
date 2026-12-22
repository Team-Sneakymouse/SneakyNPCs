# Shop Offer Availability Evaluation

Shop Offer Availability is part of the NPC's document, but evaluated once when the NPC loads, so that `ShopMenu` only receives offers that are visible for the current Shop Date. Duplicate Shop Offer item validation remains independent of availability and rejects duplicate item ids before filtering, because whether a document can be read must not depend on date-based or deterministic-random availability results.
