-- Development catalog: 50 owners, 20 listings per owner, and 20 sample reviewers.
-- The images are category-matched Unsplash photos; product records are generated demo listings.

ALTER TABLE products ADD COLUMN IF NOT EXISTS demo_seed_key VARCHAR(80);
CREATE UNIQUE INDEX IF NOT EXISTS uq_products_demo_seed_key
    ON products(demo_seed_key);

WITH owner_names(names) AS (VALUES (ARRAY[
    'Nguyễn Minh Anh','Trần Quốc Bảo','Lê Hoàng Nam','Phạm Thu Hà','Võ Gia Huy',
    'Đặng Ngọc Linh','Bùi Thanh Tùng','Đỗ Khánh Vy','Hồ Nhật Minh','Ngô Phương Thảo',
    'Dương Anh Khoa','Lý Bảo Trân','Huỳnh Đức Anh','Trương Hải Yến','Phan Tuấn Kiệt',
    'Mai Quỳnh Như','Cao Minh Quân','Vũ Thanh Mai','Đinh Thành Đạt','Tạ Ngọc Ánh',
    'Nguyễn Gia Bảo','Trần Bảo Ngọc','Lê Minh Đức','Phạm Khánh Linh','Võ Hoàng Long',
    'Đặng Thùy Dương','Bùi Quốc Hưng','Đỗ Mỹ Duyên','Hồ Thành Công','Ngô Hà My',
    'Dương Minh Trí','Lý Ngọc Hân','Huỳnh Anh Tuấn','Trương Minh Châu','Phan Hoài Nam',
    'Mai Thanh Phúc','Cao Ngọc Diệp','Vũ Khánh Toàn','Đinh Phương Uyên','Tạ Minh Nhật',
    'Nguyễn Thảo Nhi','Trần Đức Minh','Lê Bảo Anh','Phạm Gia Hân','Võ Thành Luân',
    'Đặng Minh Khang','Bùi Ngọc Mai','Đỗ Anh Dũng','Hồ Quỳnh Chi','Ngô Tuấn Anh'
]::text[]))
INSERT INTO users(full_name,email,password_hash,phone,address,district,city,role,status,
                  created_at,birthday,occupation,bio)
SELECT names[n],
       'owner.demo' || LPAD(n::text,3,'0') || '@lensrent.local',
       '$2a$10$Ok6FAvEAoJmB8urM2U13hOfGtObWcFOHsfZfYcr2O8Uig9qacTUJi',
       '0900000' || LPAD(n::text,3,'0'),
       'Số ' || (10 + n) || ' Đường Sáng Tạo',
       'Quận ' || (1 + ((n - 1) % 12)),
       (ARRAY['TP. Hồ Chí Minh','Hà Nội','Đà Nẵng','Cần Thơ','Huế','Nha Trang','Bình Dương'])[((n - 1) % 7) + 1],
       'OWNER','ACTIVE',CURRENT_TIMESTAMP - ((n::text || ' days')::interval),
       DATE '1988-01-01' + (n * 97),
       (ARRAY['Nhiếp ảnh gia','Nhà quay phim','Studio cho thuê','Nhà sáng tạo nội dung'])[((n - 1) % 4) + 1],
       'Chủ thiết bị quay chụp trên LensRent. Danh mục được kiểm tra và cập nhật trước mỗi lượt thuê.'
FROM owner_names CROSS JOIN generate_series(1,50) AS gs(n)
ON CONFLICT (email) DO NOTHING;

WITH reviewer_names(names) AS (VALUES (ARRAY[
    'Lâm Ngọc Diễm','Phan Minh Khôi','Nguyễn Hoài Thương','Trần Quốc Thịnh','Lê Thanh Vân',
    'Phạm Nhật Quang','Võ Ngọc Bích','Đặng Hoàng Phúc','Bùi Minh Châu','Đỗ Anh Thư',
    'Hồ Quốc Việt','Ngô Thu Trang','Dương Bảo Long','Lý Minh Tâm','Huỳnh Khánh An',
    'Trương Hải Đăng','Mai Ngọc Huyền','Cao Gia Khánh','Vũ Thùy Linh','Đinh Minh Hiếu'
]::text[]))
INSERT INTO users(full_name,email,password_hash,role,status,created_at,bio)
SELECT names[n],
       'renter.demo' || LPAD(n::text,3,'0') || '@lensrent.local',
       '$2a$10$Ok6FAvEAoJmB8urM2U13hOfGtObWcFOHsfZfYcr2O8Uig9qacTUJi',
       'USER','ACTIVE',CURRENT_TIMESTAMP - ((n::text || ' days')::interval),
       'Tài khoản người thuê mẫu dùng để tạo dữ liệu đánh giá thiết bị.'
FROM reviewer_names CROSS JOIN generate_series(1,20) AS gs(n)
ON CONFLICT (email) DO NOTHING;

INSERT INTO owner_stores(owner_id,store_name,description,city,address,contact_phone,contact_email,
                         business_hours,cover_image_url,updated_at)
SELECT u.id,
       u.full_name || ' Camera House',
       'Gian hàng thiết bị quay chụp mẫu trên LensRent. Có máy ảnh, ống kính và bộ phụ kiện được kiểm tra trước khi bàn giao.',
       u.city,u.address || ', ' || u.district || ', ' || u.city,u.phone,u.email,
       'Thứ 2 – Chủ nhật, 08:00 – 21:00',
       CASE (ROW_NUMBER() OVER (ORDER BY u.email)::integer - 1) % 4
         WHEN 0 THEN 'https://images.unsplash.com/photo-1767130298927-2df12c33e5d6?auto=format&fit=crop&w=1400&q=85'
         WHEN 1 THEN 'https://images.unsplash.com/photo-1768797767742-353a378404b8?auto=format&fit=crop&w=1400&q=85'
         WHEN 2 THEN 'https://images.unsplash.com/photo-1759417501792-0d188b64b774?auto=format&fit=crop&w=1400&q=85'
         ELSE 'https://images.unsplash.com/photo-1791056574617-6f2c0c570352?auto=format&fit=crop&w=1400&q=85'
       END,
       CURRENT_TIMESTAMP
FROM users u
WHERE u.email LIKE 'owner.demo%@lensrent.local'
ON CONFLICT (owner_id) DO UPDATE SET
    store_name=EXCLUDED.store_name,description=EXCLUDED.description,city=EXCLUDED.city,
    address=EXCLUDED.address,contact_phone=EXCLUDED.contact_phone,contact_email=EXCLUDED.contact_email,
    business_hours=EXCLUDED.business_hours,cover_image_url=EXCLUDED.cover_image_url,
    updated_at=CURRENT_TIMESTAMP;

INSERT INTO brands(name)
SELECT seed.name FROM (VALUES
    ('Sony'),('Canon'),('Nikon'),('Fujifilm'),('Panasonic'),('Blackmagic'),('RED'),('GoPro'),
    ('Sigma'),('Tamron'),('DJI'),('Rode'),('SmallRig'),('Manfrotto'),('Godox'),('Aputure'),('Nanlite')
) AS seed(name)
WHERE NOT EXISTS (SELECT 1 FROM brands b WHERE LOWER(b.name)=LOWER(seed.name));

WITH templates(template_no,category_slug,brand_name,model_name,item_type,details,tags,daily_price,deposit_amount) AS (
    VALUES
    (1,'camera','Sony','Alpha A7 IV','MIRRORLESS CAMERA','Máy hybrid cho ảnh thương mại, chân dung và video sự kiện.','Full-frame|Mirrorless|Ảnh & video',750000,4000000),
    (2,'camera','Canon','EOS R6 Mark II','MIRRORLESS CAMERA','Thân máy đa dụng cho chụp sự kiện, chân dung và quay nội dung.','Full-frame|Mirrorless|Chụp thiếu sáng',800000,4500000),
    (3,'camera','Nikon','Z8','MIRRORLESS CAMERA','Thân máy hiệu năng cao cho bộ ảnh quảng cáo và dự án video.','Full-frame|Mirrorless|Ảnh & video',950000,6000000),
    (4,'camera','Fujifilm','X-T5','MIRRORLESS CAMERA','Máy ảnh gọn nhẹ cho du lịch, chân dung và sản xuất nội dung.','APS-C|Mirrorless|Ảnh tĩnh',650000,3500000),
    (5,'camera','Panasonic','Lumix S5IIX','CINEMA CAMERA','Thân máy hướng tới quay phim độc lập, phỏng vấn và video thương hiệu.','Full-frame|Cinema|Video production',850000,5000000),
    (6,'camera','Blackmagic','Pocket Cinema Camera 6K Pro','CINEMA CAMERA','Máy quay cinema cho ekip nhỏ, phim ngắn và quảng cáo.','Cinema|6K class|Video production',1100000,6500000),
    (7,'camera','RED','Komodo-X 6K','CINEMA CAMERA','Thân máy cinema nhỏ gọn cho phim trường và sản xuất chuyên nghiệp.','Cinema|6K class|Production camera',2800000,18000000),
    (8,'camera','GoPro','HERO13 Black','ACTION CAMERA','Action camera cho du lịch, thể thao và góc quay POV.','Action camera|POV|Outdoor',450000,2500000),
    (9,'lens','Sony','FE 24-70mm f/2.8 GM II','STANDARD ZOOM LENS','Ống kính zoom tiêu chuẩn cho sự kiện, chân dung và thương mại.','Sony E-mount|Zoom tiêu chuẩn|f/2.8',550000,3000000),
    (10,'lens','Sony','FE 70-200mm f/2.8 GM OSS II','TELEPHOTO ZOOM LENS','Ống kính tele cho sân khấu, thể thao và chân dung ngoài trời.','Sony E-mount|Telephoto|f/2.8',650000,4000000),
    (11,'lens','Canon','RF 24-70mm f/2.8L IS USM','STANDARD ZOOM LENS','Ống kính zoom đa dụng cho máy Canon RF và các buổi chụp sự kiện.','Canon RF-mount|Zoom tiêu chuẩn|Chống rung',550000,3000000),
    (12,'lens','Canon','RF 70-200mm f/2.8L IS USM','TELEPHOTO ZOOM LENS','Ống kính tele gọn cho chân dung, sân khấu và sự kiện.','Canon RF-mount|Telephoto|Chống rung',650000,4000000),
    (13,'lens','Sigma','24-70mm f/2.8 DG DN II Art','STANDARD ZOOM LENS','Ống kính zoom khẩu lớn cho bộ ảnh cưới, thương mại và video.','Mirrorless mount|Zoom tiêu chuẩn|f/2.8',450000,2500000),
    (14,'accessory','DJI','RS 4 Pro','GIMBAL','Gimbal chống rung cho bộ máy mirrorless và các cảnh chuyển động.','Gimbal|Chống rung|Video',600000,3000000),
    (15,'accessory','DJI','Mic 2','WIRELESS MICROPHONE','Bộ micro không dây cho phỏng vấn, vlog và nội dung ngoài hiện trường.','Wireless audio|Microphone|Creator kit',350000,1800000),
    (16,'accessory','Rode','Wireless PRO','WIRELESS MICROPHONE','Bộ thu phát âm thanh không dây cho phỏng vấn và quay sự kiện.','Wireless audio|Microphone|Dual channel',400000,2000000),
    (17,'accessory','Manfrotto','MT055 Tripod Kit','TRIPOD','Chân máy ổn định cho chụp ảnh, quay phỏng vấn và cảnh tĩnh.','Tripod|Photo & video|Quick release',250000,1200000),
    (18,'studio','Aputure','300d Mark II','LED STUDIO LIGHT','Đèn LED daylight cho phỏng vấn, quay sản phẩm và set studio.','Studio lighting|Daylight|Bowens adapter',550000,3000000),
    (19,'studio','Godox','SL60IIBi','LED STUDIO LIGHT','Đèn LED hai tông màu cho livestream, video và chụp sản phẩm.','Studio lighting|Bi-color|Bowens mount',250000,1200000),
    (20,'studio','Nanlite','Forza 300B II','LED STUDIO LIGHT','Đèn LED bi-color cho set quay cơ động và studio chuyên nghiệp.','Studio lighting|Bi-color|Portable light',600000,3500000)
), listings AS (
    SELECT g.n,
           ((g.n - 1) % 50) + 1 AS owner_no,
           t.*
    FROM generate_series(1,1000) AS g(n)
    JOIN templates t ON t.template_no=((g.n - 1) / 50) + 1
), inserted_products AS (
    INSERT INTO products(owner_id,category_id,brand_id,name,description,daily_price,deposit_amount,stock,status,
                         created_at,item_type,tags,rating,featured_order,demo_seed_key)
    SELECT owner.id,category.id,brand.id,t.brand_name || ' ' || t.model_name,
           'Cho thuê ' || t.brand_name || ' ' || t.model_name || '. ' || t.details ||
           ' Thông tin bộ thuê: ' || t.tags ||
           '. Bao gồm thiết bị chính, phụ kiện tiêu chuẩn phù hợp với model, pin hoặc nguồn điện, cáp kết nối và túi bảo quản khi cần. ' ||
           'Owner kiểm tra hoạt động, ngoại hình và phụ kiện trước mỗi lần bàn giao. Vui lòng chọn ngày thuê và xác nhận phụ kiện cụ thể với cửa hàng.',
           t.daily_price + (t.owner_no % 5) * 25000,
           t.deposit_amount + (t.owner_no % 4) * 100000,
           1 + ((t.n * 7) % 4),'ACTIVE',CURRENT_TIMESTAMP - ((t.n % 180)::text || ' days')::interval,
           t.item_type,t.tags || '|Cho thuê theo ngày|Kiểm tra trước khi giao',
           (4.3 + (t.n % 8) * 0.1)::numeric(2,1),t.n % 50,
           'catalog-v32-' || LPAD(t.n::text,4,'0')
    FROM listings t
    JOIN users owner ON owner.email='owner.demo' || LPAD(t.owner_no::text,3,'0') || '@lensrent.local'
    JOIN categories category ON category.slug=t.category_slug
    JOIN brands brand ON LOWER(brand.name)=LOWER(t.brand_name)
    ON CONFLICT (demo_seed_key) DO NOTHING
    RETURNING id,demo_seed_key,category_id
)
INSERT INTO product_images(product_id,image_url,is_primary)
SELECT p.id,photo.url,(photo.ordinality=1)
FROM inserted_products p
JOIN categories category ON category.id=p.category_id
CROSS JOIN LATERAL (
    SELECT CASE category.slug
      WHEN 'camera' THEN ARRAY[
        'https://images.unsplash.com/photo-1768797767742-353a378404b8?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1760768550727-00f5e02feb72?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1771764760606-e654772df7d2?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1795537706521-63360068619f?auto=format&fit=crop&w=1100&q=85'
      ]::text[]
      WHEN 'lens' THEN ARRAY[
        'https://images.unsplash.com/photo-1650832509066-a337a7683fbd?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1634664362784-760b62d8e2bb?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1768797767742-353a378404b8?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1771764760606-e654772df7d2?auto=format&fit=crop&w=1100&q=85'
      ]::text[]
      WHEN 'accessory' THEN ARRAY[
        'https://images.unsplash.com/photo-1700929977821-e731094cf4f9?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1764664035133-0d2ca12016dd?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1641499303047-5f1c5cd5b305?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1768797767742-353a378404b8?auto=format&fit=crop&w=1100&q=85'
      ]::text[]
      ELSE ARRAY[
        'https://images.unsplash.com/photo-1767130298927-2df12c33e5d6?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1759417501792-0d188b64b774?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1791056574617-6f2c0c570352?auto=format&fit=crop&w=1100&q=85',
        'https://images.unsplash.com/photo-1641499303047-5f1c5cd5b305?auto=format&fit=crop&w=1100&q=85'
      ]::text[]
    END AS urls,
    ((RIGHT(p.demo_seed_key,4)::integer - 1) % 4) + 1 AS start_at
) image_set
CROSS JOIN LATERAL UNNEST(ARRAY[
    image_set.urls[image_set.start_at],
    image_set.urls[(image_set.start_at % 4) + 1],
    image_set.urls[((image_set.start_at + 1) % 4) + 1]
]) WITH ORDINALITY AS photo(url,ordinality);

INSERT INTO owner_product_schedules(product_id,weekend_price,is_available,updated_at)
SELECT p.id,ROUND(p.daily_price * 1.1,0),TRUE,CURRENT_TIMESTAMP
FROM products p
WHERE p.demo_seed_key LIKE 'catalog-v32-%'
ON CONFLICT (product_id) DO NOTHING;

WITH generated_reviews AS (
    SELECT p.id AS product_id,p.demo_seed_key,p.name,p.tags,
           ((RIGHT(p.demo_seed_key,4)::integer - 1) % 20) + 1 AS reviewer_no,
           RIGHT(p.demo_seed_key,4)::integer AS listing_no,
           CASE
             WHEN p.tags ILIKE '%GIMBAL%' THEN 'Gimbal cân bằng tốt, dễ lắp máy và phụ kiện được bàn giao đầy đủ.'
             WHEN p.tags ILIKE '%MICROPHONE%' THEN 'Âm thanh rõ, kết nối ổn định và bộ thu phát hoạt động đúng mô tả.'
             WHEN p.tags ILIKE '%LENS%' OR p.tags ILIKE '%ZOOM%' OR p.tags ILIKE '%TELEPHOTO%' THEN 'Ống kính lấy nét ổn định, ngoại hình đúng mô tả và được đóng gói cẩn thận.'
             WHEN p.tags ILIKE '%LIGHT%' THEN 'Thiết bị dễ thiết lập, hoạt động ổn định và có đủ phụ kiện nguồn sáng.'
             ELSE 'Thiết bị hoạt động tốt, được giao đúng lịch và tình trạng đúng như mô tả.'
           END AS comment,
           CASE WHEN RIGHT(p.demo_seed_key,4)::integer % 7=0 THEN 4 ELSE 5 END AS rating
    FROM products p
    WHERE p.demo_seed_key LIKE 'catalog-v32-%'
)
INSERT INTO product_reviews(product_id,user_id,rating,comment,is_sample,created_at)
SELECT g.product_id,u.id,g.rating,g.comment,TRUE,CURRENT_TIMESTAMP - ((g.listing_no % 120)::text || ' days')::interval
FROM generated_reviews g
JOIN users u ON u.email='renter.demo' || LPAD(g.reviewer_no::text,3,'0') || '@lensrent.local'
ON CONFLICT (product_id,user_id) DO NOTHING;

UPDATE products p
SET rating=COALESCE((SELECT ROUND(AVG(pr.rating)::numeric,1)
                     FROM product_reviews pr WHERE pr.product_id=p.id AND pr.moderation_status='VISIBLE'),p.rating)
WHERE p.demo_seed_key LIKE 'catalog-v32-%';
