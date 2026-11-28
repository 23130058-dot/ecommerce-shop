ALTER TABLE product_reviews
    ADD COLUMN IF NOT EXISTS model_sentiment VARCHAR(12),
    ADD COLUMN IF NOT EXISTS model_confidence NUMERIC(5,4);

UPDATE product_reviews
SET model_sentiment = sentiment,
    model_confidence = sentiment_confidence
WHERE sentiment_source = 'MODEL'
  AND model_sentiment IS NULL;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_product_reviews_model_sentiment') THEN
        ALTER TABLE product_reviews ADD CONSTRAINT ck_product_reviews_model_sentiment
            CHECK (model_sentiment IS NULL OR model_sentiment IN ('POSITIVE', 'NEUTRAL', 'NEGATIVE'));
    END IF;
END $$;
