-- ExamTracker 本地开发库完整重建（MySQL 8.0+）
-- 警告：本文件会删除 examtracker 库及其全部数据，并用同名库重建。
-- 执行前停止后端并备份需要保留的数据。使用有删库、建库、建表及建视图权限的本机账号。
-- 用 mysql 客户端整份导入，遇到错误立即停止。请勿使用 --force 或逐段执行。
-- 示例：mysql --host=127.0.0.1 --user=root --password --default-character-set=utf8mb4 < rebuild-examtracker.sql
-- 导入完成后，原 JDBC 库名仍为 examtracker。首次启动由后端根据环境变量创建管理员。

SET NAMES utf8mb4;
SET SESSION time_zone = '+00:00';

DROP DATABASE IF EXISTS `examtracker`;
CREATE DATABASE `examtracker` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE `examtracker`;

-- V1__system_settings.sql
CREATE TABLE system_setting (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    setting_key VARCHAR(100) NOT NULL UNIQUE,
    setting_value VARCHAR(255) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO system_setting (setting_key, setting_value) VALUES
    ('collection.default_interval_days', '7'),
    ('collection.concurrency', '3'),
    ('collection.queue_capacity', '100'),
    ('collection.scan_seconds', '60'),
    ('collection.domain_interval_seconds', '10'),
    ('review.manual_interval_days', '30'),
    ('admin.display_timezone', 'Asia/Shanghai');

-- V2__admin_accounts.sql
CREATE TABLE admin_account (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role ENUM('ADMIN','SUPER_ADMIN') NOT NULL,
    super_slot TINYINT GENERATED ALWAYS AS (IF(role = 'SUPER_ADMIN', 1, NULL)) STORED UNIQUE,
    enabled BOOLEAN NOT NULL,
    must_change_password BOOLEAN NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT super_enabled CHECK (role <> 'SUPER_ADMIN' OR enabled = TRUE)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE operation_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    actor_id BIGINT,
    action VARCHAR(64) NOT NULL,
    target_id BIGINT,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX idx_operation_time (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- V3__geography.sql
CREATE TABLE country (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code CHAR(2) NOT NULL,
    name_zh VARCHAR(128),
    name_en VARCHAR(128) NOT NULL,
    name_de VARCHAR(128),
    name_local VARCHAR(128),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

CREATE TABLE city (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    country_id BIGINT NOT NULL,
    name_zh VARCHAR(128),
    name_en VARCHAR(128) NOT NULL,
    name_de VARCHAR(128),
    name_local VARCHAR(128),
    timezone VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (country_id) REFERENCES country(id) ON DELETE RESTRICT,
    UNIQUE (country_id, name_en, timezone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

CREATE TABLE city_alias (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    city_id BIGINT NOT NULL,
    alias_name VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (city_id) REFERENCES city(id) ON DELETE RESTRICT,
    UNIQUE (city_id, alias_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

CREATE TABLE exam_center (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    city_id BIGINT NOT NULL,
    center_name VARCHAR(200) NOT NULL,
    official_url VARCHAR(1024),
    timezone VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (city_id) REFERENCES city(id) ON DELETE RESTRICT,
    UNIQUE (city_id, center_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

-- Java 21 Locale.getISOCountries() with zh-CN, en and de display names.
-- Dictionary availability does not create any collection configuration.
INSERT INTO country (code, name_zh, name_en, name_de) VALUES
    ('AD', '安道尔', 'Andorra', 'Andorra'),
    ('AE', '阿拉伯联合酋长国', 'United Arab Emirates', 'Vereinigte Arabische Emirate'),
    ('AF', '阿富汗', 'Afghanistan', 'Afghanistan'),
    ('AG', '安提瓜和巴布达', 'Antigua & Barbuda', 'Antigua und Barbuda'),
    ('AI', '安圭拉', 'Anguilla', 'Anguilla'),
    ('AL', '阿尔巴尼亚', 'Albania', 'Albanien'),
    ('AM', '亚美尼亚', 'Armenia', 'Armenien'),
    ('AO', '安哥拉', 'Angola', 'Angola'),
    ('AQ', '南极洲', 'Antarctica', 'Antarktis'),
    ('AR', '阿根廷', 'Argentina', 'Argentinien'),
    ('AS', '美属萨摩亚', 'American Samoa', 'Amerikanisch-Samoa'),
    ('AT', '奥地利', 'Austria', 'Österreich'),
    ('AU', '澳大利亚', 'Australia', 'Australien'),
    ('AW', '阿鲁巴', 'Aruba', 'Aruba'),
    ('AX', '奥兰群岛', 'Åland Islands', 'Ålandinseln'),
    ('AZ', '阿塞拜疆', 'Azerbaijan', 'Aserbaidschan'),
    ('BA', '波斯尼亚和黑塞哥维那', 'Bosnia & Herzegovina', 'Bosnien und Herzegowina'),
    ('BB', '巴巴多斯', 'Barbados', 'Barbados'),
    ('BD', '孟加拉国', 'Bangladesh', 'Bangladesch'),
    ('BE', '比利时', 'Belgium', 'Belgien'),
    ('BF', '布基纳法索', 'Burkina Faso', 'Burkina Faso'),
    ('BG', '保加利亚', 'Bulgaria', 'Bulgarien'),
    ('BH', '巴林', 'Bahrain', 'Bahrain'),
    ('BI', '布隆迪', 'Burundi', 'Burundi'),
    ('BJ', '贝宁', 'Benin', 'Benin'),
    ('BL', '圣巴泰勒米', 'St. Barthélemy', 'St. Barthélemy'),
    ('BM', '百慕大', 'Bermuda', 'Bermuda'),
    ('BN', '文莱', 'Brunei', 'Brunei Darussalam'),
    ('BO', '玻利维亚', 'Bolivia', 'Bolivien'),
    ('BQ', '荷属加勒比区', 'Caribbean Netherlands', 'Karibische Niederlande'),
    ('BR', '巴西', 'Brazil', 'Brasilien'),
    ('BS', '巴哈马', 'Bahamas', 'Bahamas'),
    ('BT', '不丹', 'Bhutan', 'Bhutan'),
    ('BV', '布韦岛', 'Bouvet Island', 'Bouvetinsel'),
    ('BW', '博茨瓦纳', 'Botswana', 'Botsuana'),
    ('BY', '白俄罗斯', 'Belarus', 'Belarus'),
    ('BZ', '伯利兹', 'Belize', 'Belize'),
    ('CA', '加拿大', 'Canada', 'Kanada'),
    ('CC', '科科斯（基林）群岛', 'Cocos (Keeling) Islands', 'Kokosinseln'),
    ('CD', '刚果（金）', 'Congo - Kinshasa', 'Kongo-Kinshasa'),
    ('CF', '中非共和国', 'Central African Republic', 'Zentralafrikanische Republik'),
    ('CG', '刚果（布）', 'Congo - Brazzaville', 'Kongo-Brazzaville'),
    ('CH', '瑞士', 'Switzerland', 'Schweiz'),
    ('CI', '科特迪瓦', 'Côte d’Ivoire', 'Côte d’Ivoire'),
    ('CK', '库克群岛', 'Cook Islands', 'Cookinseln'),
    ('CL', '智利', 'Chile', 'Chile'),
    ('CM', '喀麦隆', 'Cameroon', 'Kamerun'),
    ('CN', '中国', 'China', 'China'),
    ('CO', '哥伦比亚', 'Colombia', 'Kolumbien'),
    ('CR', '哥斯达黎加', 'Costa Rica', 'Costa Rica'),
    ('CU', '古巴', 'Cuba', 'Kuba'),
    ('CV', '佛得角', 'Cape Verde', 'Cabo Verde'),
    ('CW', '库拉索', 'Curaçao', 'Curaçao'),
    ('CX', '圣诞岛', 'Christmas Island', 'Weihnachtsinsel'),
    ('CY', '塞浦路斯', 'Cyprus', 'Zypern'),
    ('CZ', '捷克', 'Czechia', 'Tschechien'),
    ('DE', '德国', 'Germany', 'Deutschland'),
    ('DJ', '吉布提', 'Djibouti', 'Dschibuti'),
    ('DK', '丹麦', 'Denmark', 'Dänemark'),
    ('DM', '多米尼克', 'Dominica', 'Dominica'),
    ('DO', '多米尼加共和国', 'Dominican Republic', 'Dominikanische Republik'),
    ('DZ', '阿尔及利亚', 'Algeria', 'Algerien'),
    ('EC', '厄瓜多尔', 'Ecuador', 'Ecuador'),
    ('EE', '爱沙尼亚', 'Estonia', 'Estland'),
    ('EG', '埃及', 'Egypt', 'Ägypten'),
    ('EH', '西撒哈拉', 'Western Sahara', 'Westsahara'),
    ('ER', '厄立特里亚', 'Eritrea', 'Eritrea'),
    ('ES', '西班牙', 'Spain', 'Spanien'),
    ('ET', '埃塞俄比亚', 'Ethiopia', 'Äthiopien'),
    ('FI', '芬兰', 'Finland', 'Finnland'),
    ('FJ', '斐济', 'Fiji', 'Fidschi'),
    ('FK', '福克兰群岛', 'Falkland Islands', 'Falklandinseln'),
    ('FM', '密克罗尼西亚', 'Micronesia', 'Mikronesien'),
    ('FO', '法罗群岛', 'Faroe Islands', 'Färöer'),
    ('FR', '法国', 'France', 'Frankreich'),
    ('GA', '加蓬', 'Gabon', 'Gabun'),
    ('GB', '英国', 'United Kingdom', 'Vereinigtes Königreich'),
    ('GD', '格林纳达', 'Grenada', 'Grenada'),
    ('GE', '格鲁吉亚', 'Georgia', 'Georgien'),
    ('GF', '法属圭亚那', 'French Guiana', 'Französisch-Guayana'),
    ('GG', '根西岛', 'Guernsey', 'Guernsey'),
    ('GH', '加纳', 'Ghana', 'Ghana'),
    ('GI', '直布罗陀', 'Gibraltar', 'Gibraltar'),
    ('GL', '格陵兰', 'Greenland', 'Grönland'),
    ('GM', '冈比亚', 'Gambia', 'Gambia'),
    ('GN', '几内亚', 'Guinea', 'Guinea'),
    ('GP', '瓜德罗普', 'Guadeloupe', 'Guadeloupe'),
    ('GQ', '赤道几内亚', 'Equatorial Guinea', 'Äquatorialguinea'),
    ('GR', '希腊', 'Greece', 'Griechenland'),
    ('GS', '南乔治亚和南桑威奇群岛', 'South Georgia & South Sandwich Islands', 'Südgeorgien und die Südlichen Sandwichinseln'),
    ('GT', '危地马拉', 'Guatemala', 'Guatemala'),
    ('GU', '关岛', 'Guam', 'Guam'),
    ('GW', '几内亚比绍', 'Guinea-Bissau', 'Guinea-Bissau'),
    ('GY', '圭亚那', 'Guyana', 'Guyana'),
    ('HK', '中国香港特别行政区', 'Hong Kong SAR China', 'Sonderverwaltungsregion Hongkong'),
    ('HM', '赫德岛和麦克唐纳群岛', 'Heard & McDonald Islands', 'Heard und McDonaldinseln'),
    ('HN', '洪都拉斯', 'Honduras', 'Honduras'),
    ('HR', '克罗地亚', 'Croatia', 'Kroatien'),
    ('HT', '海地', 'Haiti', 'Haiti'),
    ('HU', '匈牙利', 'Hungary', 'Ungarn'),
    ('ID', '印度尼西亚', 'Indonesia', 'Indonesien'),
    ('IE', '爱尔兰', 'Ireland', 'Irland'),
    ('IL', '以色列', 'Israel', 'Israel'),
    ('IM', '马恩岛', 'Isle of Man', 'Isle of Man'),
    ('IN', '印度', 'India', 'Indien'),
    ('IO', '英属印度洋领地', 'British Indian Ocean Territory', 'Britisches Territorium im Indischen Ozean'),
    ('IQ', '伊拉克', 'Iraq', 'Irak'),
    ('IR', '伊朗', 'Iran', 'Iran'),
    ('IS', '冰岛', 'Iceland', 'Island'),
    ('IT', '意大利', 'Italy', 'Italien'),
    ('JE', '泽西岛', 'Jersey', 'Jersey'),
    ('JM', '牙买加', 'Jamaica', 'Jamaika'),
    ('JO', '约旦', 'Jordan', 'Jordanien'),
    ('JP', '日本', 'Japan', 'Japan'),
    ('KE', '肯尼亚', 'Kenya', 'Kenia'),
    ('KG', '吉尔吉斯斯坦', 'Kyrgyzstan', 'Kirgisistan'),
    ('KH', '柬埔寨', 'Cambodia', 'Kambodscha'),
    ('KI', '基里巴斯', 'Kiribati', 'Kiribati'),
    ('KM', '科摩罗', 'Comoros', 'Komoren'),
    ('KN', '圣基茨和尼维斯', 'St. Kitts & Nevis', 'St. Kitts und Nevis'),
    ('KP', '朝鲜', 'North Korea', 'Nordkorea'),
    ('KR', '韩国', 'South Korea', 'Südkorea'),
    ('KW', '科威特', 'Kuwait', 'Kuwait'),
    ('KY', '开曼群岛', 'Cayman Islands', 'Kaimaninseln'),
    ('KZ', '哈萨克斯坦', 'Kazakhstan', 'Kasachstan'),
    ('LA', '老挝', 'Laos', 'Laos'),
    ('LB', '黎巴嫩', 'Lebanon', 'Libanon'),
    ('LC', '圣卢西亚', 'St. Lucia', 'St. Lucia'),
    ('LI', '列支敦士登', 'Liechtenstein', 'Liechtenstein'),
    ('LK', '斯里兰卡', 'Sri Lanka', 'Sri Lanka'),
    ('LR', '利比里亚', 'Liberia', 'Liberia'),
    ('LS', '莱索托', 'Lesotho', 'Lesotho'),
    ('LT', '立陶宛', 'Lithuania', 'Litauen'),
    ('LU', '卢森堡', 'Luxembourg', 'Luxemburg'),
    ('LV', '拉脱维亚', 'Latvia', 'Lettland'),
    ('LY', '利比亚', 'Libya', 'Libyen'),
    ('MA', '摩洛哥', 'Morocco', 'Marokko'),
    ('MC', '摩纳哥', 'Monaco', 'Monaco'),
    ('MD', '摩尔多瓦', 'Moldova', 'Republik Moldau'),
    ('ME', '黑山', 'Montenegro', 'Montenegro'),
    ('MF', '法属圣马丁', 'St. Martin', 'St. Martin'),
    ('MG', '马达加斯加', 'Madagascar', 'Madagaskar'),
    ('MH', '马绍尔群岛', 'Marshall Islands', 'Marshallinseln'),
    ('MK', '北马其顿', 'North Macedonia', 'Nordmazedonien'),
    ('ML', '马里', 'Mali', 'Mali'),
    ('MM', '缅甸', 'Myanmar (Burma)', 'Myanmar'),
    ('MN', '蒙古', 'Mongolia', 'Mongolei'),
    ('MO', '中国澳门特别行政区', 'Macao SAR China', 'Sonderverwaltungsregion Macau'),
    ('MP', '北马里亚纳群岛', 'Northern Mariana Islands', 'Nördliche Marianen'),
    ('MQ', '马提尼克', 'Martinique', 'Martinique'),
    ('MR', '毛里塔尼亚', 'Mauritania', 'Mauretanien'),
    ('MS', '蒙特塞拉特', 'Montserrat', 'Montserrat'),
    ('MT', '马耳他', 'Malta', 'Malta'),
    ('MU', '毛里求斯', 'Mauritius', 'Mauritius'),
    ('MV', '马尔代夫', 'Maldives', 'Malediven'),
    ('MW', '马拉维', 'Malawi', 'Malawi'),
    ('MX', '墨西哥', 'Mexico', 'Mexiko'),
    ('MY', '马来西亚', 'Malaysia', 'Malaysia'),
    ('MZ', '莫桑比克', 'Mozambique', 'Mosambik'),
    ('NA', '纳米比亚', 'Namibia', 'Namibia'),
    ('NC', '新喀里多尼亚', 'New Caledonia', 'Neukaledonien'),
    ('NE', '尼日尔', 'Niger', 'Niger'),
    ('NF', '诺福克岛', 'Norfolk Island', 'Norfolkinsel'),
    ('NG', '尼日利亚', 'Nigeria', 'Nigeria'),
    ('NI', '尼加拉瓜', 'Nicaragua', 'Nicaragua'),
    ('NL', '荷兰', 'Netherlands', 'Niederlande'),
    ('NO', '挪威', 'Norway', 'Norwegen'),
    ('NP', '尼泊尔', 'Nepal', 'Nepal'),
    ('NR', '瑙鲁', 'Nauru', 'Nauru'),
    ('NU', '纽埃', 'Niue', 'Niue'),
    ('NZ', '新西兰', 'New Zealand', 'Neuseeland'),
    ('OM', '阿曼', 'Oman', 'Oman'),
    ('PA', '巴拿马', 'Panama', 'Panama'),
    ('PE', '秘鲁', 'Peru', 'Peru'),
    ('PF', '法属波利尼西亚', 'French Polynesia', 'Französisch-Polynesien'),
    ('PG', '巴布亚新几内亚', 'Papua New Guinea', 'Papua-Neuguinea'),
    ('PH', '菲律宾', 'Philippines', 'Philippinen'),
    ('PK', '巴基斯坦', 'Pakistan', 'Pakistan'),
    ('PL', '波兰', 'Poland', 'Polen'),
    ('PM', '圣皮埃尔和密克隆群岛', 'St. Pierre & Miquelon', 'St. Pierre und Miquelon'),
    ('PN', '皮特凯恩群岛', 'Pitcairn Islands', 'Pitcairninseln'),
    ('PR', '波多黎各', 'Puerto Rico', 'Puerto Rico'),
    ('PS', '巴勒斯坦领土', 'Palestinian Territories', 'Palästinensische Autonomiegebiete'),
    ('PT', '葡萄牙', 'Portugal', 'Portugal'),
    ('PW', '帕劳', 'Palau', 'Palau'),
    ('PY', '巴拉圭', 'Paraguay', 'Paraguay'),
    ('QA', '卡塔尔', 'Qatar', 'Katar'),
    ('RE', '留尼汪', 'Réunion', 'Réunion'),
    ('RO', '罗马尼亚', 'Romania', 'Rumänien'),
    ('RS', '塞尔维亚', 'Serbia', 'Serbien'),
    ('RU', '俄罗斯', 'Russia', 'Russland'),
    ('RW', '卢旺达', 'Rwanda', 'Ruanda'),
    ('SA', '沙特阿拉伯', 'Saudi Arabia', 'Saudi-Arabien'),
    ('SB', '所罗门群岛', 'Solomon Islands', 'Salomonen'),
    ('SC', '塞舌尔', 'Seychelles', 'Seychellen'),
    ('SD', '苏丹', 'Sudan', 'Sudan'),
    ('SE', '瑞典', 'Sweden', 'Schweden'),
    ('SG', '新加坡', 'Singapore', 'Singapur'),
    ('SH', '圣赫勒拿', 'St. Helena', 'St. Helena'),
    ('SI', '斯洛文尼亚', 'Slovenia', 'Slowenien'),
    ('SJ', '斯瓦尔巴和扬马延', 'Svalbard & Jan Mayen', 'Spitzbergen und Jan Mayen'),
    ('SK', '斯洛伐克', 'Slovakia', 'Slowakei'),
    ('SL', '塞拉利昂', 'Sierra Leone', 'Sierra Leone'),
    ('SM', '圣马力诺', 'San Marino', 'San Marino'),
    ('SN', '塞内加尔', 'Senegal', 'Senegal'),
    ('SO', '索马里', 'Somalia', 'Somalia'),
    ('SR', '苏里南', 'Suriname', 'Suriname'),
    ('SS', '南苏丹', 'South Sudan', 'Südsudan'),
    ('ST', '圣多美和普林西比', 'São Tomé & Príncipe', 'São Tomé und Príncipe'),
    ('SV', '萨尔瓦多', 'El Salvador', 'El Salvador'),
    ('SX', '荷属圣马丁', 'Sint Maarten', 'Sint Maarten'),
    ('SY', '叙利亚', 'Syria', 'Syrien'),
    ('SZ', '斯威士兰', 'Eswatini', 'Eswatini'),
    ('TC', '特克斯和凯科斯群岛', 'Turks & Caicos Islands', 'Turks- und Caicosinseln'),
    ('TD', '乍得', 'Chad', 'Tschad'),
    ('TF', '法属南部领地', 'French Southern Territories', 'Französische Süd- und Antarktisgebiete'),
    ('TG', '多哥', 'Togo', 'Togo'),
    ('TH', '泰国', 'Thailand', 'Thailand'),
    ('TJ', '塔吉克斯坦', 'Tajikistan', 'Tadschikistan'),
    ('TK', '托克劳', 'Tokelau', 'Tokelau'),
    ('TL', '东帝汶', 'Timor-Leste', 'Timor-Leste'),
    ('TM', '土库曼斯坦', 'Turkmenistan', 'Turkmenistan'),
    ('TN', '突尼斯', 'Tunisia', 'Tunesien'),
    ('TO', '汤加', 'Tonga', 'Tonga'),
    ('TR', '土耳其', 'Türkiye', 'Türkei'),
    ('TT', '特立尼达和多巴哥', 'Trinidad & Tobago', 'Trinidad und Tobago'),
    ('TV', '图瓦卢', 'Tuvalu', 'Tuvalu'),
    ('TW', '台湾', 'Taiwan', 'Taiwan'),
    ('TZ', '坦桑尼亚', 'Tanzania', 'Tansania'),
    ('UA', '乌克兰', 'Ukraine', 'Ukraine'),
    ('UG', '乌干达', 'Uganda', 'Uganda'),
    ('UM', '美国本土外小岛屿', 'U.S. Outlying Islands', 'Amerikanische Überseeinseln'),
    ('US', '美国', 'United States', 'Vereinigte Staaten'),
    ('UY', '乌拉圭', 'Uruguay', 'Uruguay'),
    ('UZ', '乌兹别克斯坦', 'Uzbekistan', 'Usbekistan'),
    ('VA', '梵蒂冈', 'Vatican City', 'Vatikanstadt'),
    ('VC', '圣文森特和格林纳丁斯', 'St. Vincent & Grenadines', 'St. Vincent und die Grenadinen'),
    ('VE', '委内瑞拉', 'Venezuela', 'Venezuela'),
    ('VG', '英属维尔京群岛', 'British Virgin Islands', 'Britische Jungferninseln'),
    ('VI', '美属维尔京群岛', 'U.S. Virgin Islands', 'Amerikanische Jungferninseln'),
    ('VN', '越南', 'Vietnam', 'Vietnam'),
    ('VU', '瓦努阿图', 'Vanuatu', 'Vanuatu'),
    ('WF', '瓦利斯和富图纳', 'Wallis & Futuna', 'Wallis und Futuna'),
    ('WS', '萨摩亚', 'Samoa', 'Samoa'),
    ('YE', '也门', 'Yemen', 'Jemen'),
    ('YT', '马约特', 'Mayotte', 'Mayotte'),
    ('ZA', '南非', 'South Africa', 'Südafrika'),
    ('ZM', '赞比亚', 'Zambia', 'Sambia'),
    ('ZW', '津巴布韦', 'Zimbabwe', 'Simbabwe');

UPDATE country SET name_local = 'Deutschland' WHERE code = 'DE';
UPDATE country SET name_local = '中国' WHERE code = 'CN';
UPDATE country SET name_local = '日本' WHERE code = 'JP';
UPDATE country SET name_local = '대한민국' WHERE code = 'KR';

-- V4__exam_catalog.sql
CREATE TABLE exam_language (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    code CHAR(2) NOT NULL,
    name_zh VARCHAR(128),
    name_en VARCHAR(128) NOT NULL,
    name_de VARCHAR(128),
    name_local VARCHAR(128),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

CREATE TABLE exam_brand (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

CREATE TABLE exam_level (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

CREATE TABLE exam_type (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    brand_id BIGINT NOT NULL,
    language_id BIGINT NOT NULL,
    name VARCHAR(200) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (brand_id) REFERENCES exam_brand(id) ON DELETE RESTRICT,
    FOREIGN KEY (language_id) REFERENCES exam_language(id) ON DELETE RESTRICT,
    UNIQUE (brand_id, language_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_ci;

CREATE TABLE exam_type_level (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    type_id BIGINT NOT NULL,
    level_id BIGINT NOT NULL,
    UNIQUE (type_id, level_id),
    FOREIGN KEY (type_id) REFERENCES exam_type(id) ON DELETE RESTRICT,
    FOREIGN KEY (level_id) REFERENCES exam_level(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- JDK 21 ISO languages, excluding legacy duplicate codes in/iw/ji/mo.
INSERT INTO exam_language (code, name_zh, name_en, name_de) VALUES
    ('aa', '阿法尔语', 'Afar', 'Afar'),
    ('ab', '阿布哈西亚语', 'Abkhazian', 'Abchasisch'),
    ('ae', '阿维斯塔语', 'Avestan', 'Avestisch'),
    ('af', '南非荷兰语', 'Afrikaans', 'Afrikaans'),
    ('ak', '阿肯语', 'Akan', 'Akan'),
    ('am', '阿姆哈拉语', 'Amharic', 'Amharisch'),
    ('an', '阿拉贡语', 'Aragonese', 'Aragonesisch'),
    ('ar', '阿拉伯语', 'Arabic', 'Arabisch'),
    ('as', '阿萨姆语', 'Assamese', 'Assamesisch'),
    ('av', '阿瓦尔语', 'Avaric', 'Awarisch'),
    ('ay', '艾马拉语', 'Aymara', 'Aymara'),
    ('az', '阿塞拜疆语', 'Azerbaijani', 'Aserbaidschanisch'),
    ('ba', '巴什基尔语', 'Bashkir', 'Baschkirisch'),
    ('be', '白俄罗斯语', 'Belarusian', 'Belarussisch'),
    ('bg', '保加利亚语', 'Bulgarian', 'Bulgarisch'),
    ('bh', '比哈尔文', 'Bihari', 'Biharisch'),
    ('bi', '比斯拉马语', 'Bislama', 'Bislama'),
    ('bm', '班巴拉语', 'Bambara', 'Bambara'),
    ('bn', '孟加拉语', 'Bangla', 'Bengalisch'),
    ('bo', '藏语', 'Tibetan', 'Tibetisch'),
    ('br', '布列塔尼语', 'Breton', 'Bretonisch'),
    ('bs', '波斯尼亚语', 'Bosnian', 'Bosnisch'),
    ('ca', '加泰罗尼亚语', 'Catalan', 'Katalanisch'),
    ('ce', '车臣语', 'Chechen', 'Tschetschenisch'),
    ('ch', '查莫罗语', 'Chamorro', 'Chamorro'),
    ('co', '科西嘉语', 'Corsican', 'Korsisch'),
    ('cr', '克里语', 'Cree', 'Cree'),
    ('cs', '捷克语', 'Czech', 'Tschechisch'),
    ('cu', '教会斯拉夫语', 'Church Slavic', 'Kirchenslawisch'),
    ('cv', '楚瓦什语', 'Chuvash', 'Tschuwaschisch'),
    ('cy', '威尔士语', 'Welsh', 'Walisisch'),
    ('da', '丹麦语', 'Danish', 'Dänisch'),
    ('de', '德语', 'German', 'Deutsch'),
    ('dv', '迪维希语', 'Divehi', 'Dhivehi'),
    ('dz', '宗卡语', 'Dzongkha', 'Dzongkha'),
    ('ee', '埃维语', 'Ewe', 'Ewe'),
    ('el', '希腊语', 'Greek', 'Griechisch'),
    ('en', '英语', 'English', 'Englisch'),
    ('eo', '世界语', 'Esperanto', 'Esperanto'),
    ('es', '西班牙语', 'Spanish', 'Spanisch'),
    ('et', '爱沙尼亚语', 'Estonian', 'Estnisch'),
    ('eu', '巴斯克语', 'Basque', 'Baskisch'),
    ('fa', '波斯语', 'Persian', 'Persisch'),
    ('ff', '富拉语', 'Fula', 'Ful'),
    ('fi', '芬兰语', 'Finnish', 'Finnisch'),
    ('fj', '斐济语', 'Fijian', 'Fidschi'),
    ('fo', '法罗语', 'Faroese', 'Färöisch'),
    ('fr', '法语', 'French', 'Französisch'),
    ('fy', '西弗里西亚语', 'Western Frisian', 'Westfriesisch'),
    ('ga', '爱尔兰语', 'Irish', 'Irisch'),
    ('gd', '苏格兰盖尔语', 'Scottish Gaelic', 'Gälisch (Schottland)'),
    ('gl', '加利西亚语', 'Galician', 'Galicisch'),
    ('gn', '瓜拉尼语', 'Guarani', 'Guaraní'),
    ('gu', '古吉拉特语', 'Gujarati', 'Gujarati'),
    ('gv', '马恩语', 'Manx', 'Manx'),
    ('ha', '豪萨语', 'Hausa', 'Haussa'),
    ('he', '希伯来语', 'Hebrew', 'Hebräisch'),
    ('hi', '印地语', 'Hindi', 'Hindi'),
    ('ho', '希里莫图语', 'Hiri Motu', 'Hiri-Motu'),
    ('hr', '克罗地亚语', 'Croatian', 'Kroatisch'),
    ('ht', '海地克里奥尔语', 'Haitian Creole', 'Haiti-Kreolisch'),
    ('hu', '匈牙利语', 'Hungarian', 'Ungarisch'),
    ('hy', '亚美尼亚语', 'Armenian', 'Armenisch'),
    ('hz', '赫雷罗语', 'Herero', 'Herero'),
    ('ia', '国际语', 'Interlingua', 'Interlingua'),
    ('id', '印度尼西亚语', 'Indonesian', 'Indonesisch'),
    ('ie', '国际文字（E）', 'Interlingue', 'Interlingue'),
    ('ig', '伊博语', 'Igbo', 'Igbo'),
    ('ii', '四川彝语', 'Sichuan Yi', 'Yi'),
    ('ik', '伊努皮克语', 'Inupiaq', 'Inupiak'),
    ('io', '伊多语', 'Ido', 'Ido'),
    ('is', '冰岛语', 'Icelandic', 'Isländisch'),
    ('it', '意大利语', 'Italian', 'Italienisch'),
    ('iu', '因纽特语', 'Inuktitut', 'Inuktitut'),
    ('ja', '日语', 'Japanese', 'Japanisch'),
    ('jv', '爪哇语', 'Javanese', 'Javanisch'),
    ('ka', '格鲁吉亚语', 'Georgian', 'Georgisch'),
    ('kg', '刚果语', 'Kongo', 'Kongolesisch'),
    ('ki', '吉库尤语', 'Kikuyu', 'Kikuyu'),
    ('kj', '宽亚玛语', 'Kuanyama', 'Kwanyama'),
    ('kk', '哈萨克语', 'Kazakh', 'Kasachisch'),
    ('kl', '格陵兰语', 'Kalaallisut', 'Grönländisch'),
    ('km', '高棉语', 'Khmer', 'Khmer'),
    ('kn', '卡纳达语', 'Kannada', 'Kannada'),
    ('ko', '韩语', 'Korean', 'Koreanisch'),
    ('kr', '卡努里语', 'Kanuri', 'Kanuri'),
    ('ks', '克什米尔语', 'Kashmiri', 'Kaschmiri'),
    ('ku', '库尔德语', 'Kurdish', 'Kurdisch'),
    ('kv', '科米语', 'Komi', 'Komi'),
    ('kw', '康沃尔语', 'Cornish', 'Kornisch'),
    ('ky', '柯尔克孜语', 'Kyrgyz', 'Kirgisisch'),
    ('la', '拉丁语', 'Latin', 'Latein'),
    ('lb', '卢森堡语', 'Luxembourgish', 'Luxemburgisch'),
    ('lg', '卢干达语', 'Ganda', 'Ganda'),
    ('li', '林堡语', 'Limburgish', 'Limburgisch'),
    ('ln', '林加拉语', 'Lingala', 'Lingala'),
    ('lo', '老挝语', 'Lao', 'Laotisch'),
    ('lt', '立陶宛语', 'Lithuanian', 'Litauisch'),
    ('lu', '鲁巴加丹加语', 'Luba-Katanga', 'Luba-Katanga'),
    ('lv', '拉脱维亚语', 'Latvian', 'Lettisch'),
    ('mg', '马拉加斯语', 'Malagasy', 'Malagasy'),
    ('mh', '马绍尔语', 'Marshallese', 'Marschallesisch'),
    ('mi', '毛利语', 'Māori', 'Māori'),
    ('mk', '马其顿语', 'Macedonian', 'Mazedonisch'),
    ('ml', '马拉雅拉姆语', 'Malayalam', 'Malayalam'),
    ('mn', '蒙古语', 'Mongolian', 'Mongolisch'),
    ('mr', '马拉地语', 'Marathi', 'Marathi'),
    ('ms', '马来语', 'Malay', 'Malaiisch'),
    ('mt', '马耳他语', 'Maltese', 'Maltesisch'),
    ('my', '缅甸语', 'Burmese', 'Birmanisch'),
    ('na', '瑙鲁语', 'Nauru', 'Nauruisch'),
    ('nb', '书面挪威语', 'Norwegian Bokmål', 'Norwegisch (Bokmål)'),
    ('nd', '北恩德贝勒语', 'North Ndebele', 'Nord-Ndebele'),
    ('ne', '尼泊尔语', 'Nepali', 'Nepalesisch'),
    ('ng', '恩东加语', 'Ndonga', 'Ndonga'),
    ('nl', '荷兰语', 'Dutch', 'Niederländisch'),
    ('nn', '挪威尼诺斯克语', 'Norwegian Nynorsk', 'Norwegisch (Nynorsk)'),
    ('no', '挪威语', 'Norwegian', 'Norwegisch'),
    ('nr', '南恩德贝勒语', 'South Ndebele', 'Süd-Ndebele'),
    ('nv', '纳瓦霍语', 'Navajo', 'Navajo'),
    ('ny', '齐切瓦语', 'Nyanja', 'Nyanja'),
    ('oc', '奥克语', 'Occitan', 'Okzitanisch'),
    ('oj', '奥吉布瓦语', 'Ojibwa', 'Ojibwa'),
    ('om', '奥罗莫语', 'Oromo', 'Oromo'),
    ('or', '奥里亚语', 'Odia', 'Oriya'),
    ('os', '奥塞梯语', 'Ossetic', 'Ossetisch'),
    ('pa', '旁遮普语', 'Punjabi', 'Punjabi'),
    ('pi', '巴利语', 'Pali', 'Pali'),
    ('pl', '波兰语', 'Polish', 'Polnisch'),
    ('ps', '普什图语', 'Pashto', 'Paschtu'),
    ('pt', '葡萄牙语', 'Portuguese', 'Portugiesisch'),
    ('qu', '克丘亚语', 'Quechua', 'Quechua'),
    ('rm', '罗曼什语', 'Romansh', 'Rätoromanisch'),
    ('rn', '隆迪语', 'Rundi', 'Rundi'),
    ('ro', '罗马尼亚语', 'Romanian', 'Rumänisch'),
    ('ru', '俄语', 'Russian', 'Russisch'),
    ('rw', '卢旺达语', 'Kinyarwanda', 'Kinyarwanda'),
    ('sa', '梵语', 'Sanskrit', 'Sanskrit'),
    ('sc', '萨丁语', 'Sardinian', 'Sardisch'),
    ('sd', '信德语', 'Sindhi', 'Sindhi'),
    ('se', '北方萨米语', 'Northern Sami', 'Nordsamisch'),
    ('sg', '桑戈语', 'Sango', 'Sango'),
    ('si', '僧伽罗语', 'Sinhala', 'Singhalesisch'),
    ('sk', '斯洛伐克语', 'Slovak', 'Slowakisch'),
    ('sl', '斯洛文尼亚语', 'Slovenian', 'Slowenisch'),
    ('sm', '萨摩亚语', 'Samoan', 'Samoanisch'),
    ('sn', '绍纳语', 'Shona', 'Shona'),
    ('so', '索马里语', 'Somali', 'Somali'),
    ('sq', '阿尔巴尼亚语', 'Albanian', 'Albanisch'),
    ('sr', '塞尔维亚语', 'Serbian', 'Serbisch'),
    ('ss', '斯瓦蒂语', 'Swati', 'Swazi'),
    ('st', '南索托语', 'Southern Sotho', 'Süd-Sotho'),
    ('su', '巽他语', 'Sundanese', 'Sundanesisch'),
    ('sv', '瑞典语', 'Swedish', 'Schwedisch'),
    ('sw', '斯瓦希里语', 'Swahili', 'Suaheli'),
    ('ta', '泰米尔语', 'Tamil', 'Tamil'),
    ('te', '泰卢固语', 'Telugu', 'Telugu'),
    ('tg', '塔吉克语', 'Tajik', 'Tadschikisch'),
    ('th', '泰语', 'Thai', 'Thailändisch'),
    ('ti', '提格利尼亚语', 'Tigrinya', 'Tigrinya'),
    ('tk', '土库曼语', 'Turkmen', 'Turkmenisch'),
    ('tl', '他加禄语', 'Tagalog', 'Tagalog'),
    ('tn', '茨瓦纳语', 'Tswana', 'Tswana'),
    ('to', '汤加语', 'Tongan', 'Tongaisch'),
    ('tr', '土耳其语', 'Turkish', 'Türkisch'),
    ('ts', '聪加语', 'Tsonga', 'Tsonga'),
    ('tt', '鞑靼语', 'Tatar', 'Tatarisch'),
    ('tw', '契维语', 'Twi', 'Twi'),
    ('ty', '塔希提语', 'Tahitian', 'Tahitisch'),
    ('ug', '维吾尔语', 'Uyghur', 'Uigurisch'),
    ('uk', '乌克兰语', 'Ukrainian', 'Ukrainisch'),
    ('ur', '乌尔都语', 'Urdu', 'Urdu'),
    ('uz', '乌兹别克语', 'Uzbek', 'Usbekisch'),
    ('ve', '文达语', 'Venda', 'Venda'),
    ('vi', '越南语', 'Vietnamese', 'Vietnamesisch'),
    ('vo', '沃拉普克语', 'Volapük', 'Volapük'),
    ('wa', '瓦隆语', 'Walloon', 'Wallonisch'),
    ('wo', '沃洛夫语', 'Wolof', 'Wolof'),
    ('xh', '科萨语', 'Xhosa', 'Xhosa'),
    ('yi', '意第绪语', 'Yiddish', 'Jiddisch'),
    ('yo', '约鲁巴语', 'Yoruba', 'Yoruba'),
    ('za', '壮语', 'Zhuang', 'Zhuang'),
    ('zh', '中文', 'Chinese', 'Chinesisch'),
    ('zu', '祖鲁语', 'Zulu', 'Zulu');

INSERT INTO exam_brand (name) VALUES
    ('IELTS'), ('Goethe'), ('TOEFL'), ('telc'), ('TestDaF'), ('TOPIK');
INSERT INTO exam_level (name) VALUES ('A1'), ('A2'), ('B1'), ('B2'), ('C1'), ('C2');

INSERT INTO exam_type (brand_id, language_id, name)
SELECT b.id, l.id, t.title
FROM (
    SELECT 'IELTS' AS brand, 'en' AS lang, 'IELTS Academic' AS title
    UNION ALL SELECT 'IELTS', 'en', 'IELTS General Training'
    UNION ALL SELECT 'Goethe', 'de', 'Goethe-Zertifikat'
) t
JOIN exam_brand b ON b.name = t.brand
JOIN exam_language l ON l.code = t.lang;

INSERT INTO exam_type_level (type_id, level_id)
SELECT t.id, l.id FROM exam_type t CROSS JOIN exam_level l
WHERE t.name = 'Goethe-Zertifikat';

-- V5__exam_sessions.sql
CREATE TABLE exam_session (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    type_id BIGINT NOT NULL,
    level_id BIGINT,
    country_id BIGINT NOT NULL,
    city_id BIGINT,
    center_id BIGINT,
    parent_session_id BIGINT,
    exam_date_start DATE NOT NULL,
    exam_date_end DATE,
    timezone VARCHAR(64) NOT NULL,
    archive_at DATETIME(3) NOT NULL,
    status ENUM('SCHEDULED','POSTPONED','CANCELLED','RESCHEDULED') NOT NULL,
    published BOOLEAN NOT NULL,
    entry_type ENUM('MANUAL','AUTOMATIC') NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT,
    updated_by BIGINT,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (type_id) REFERENCES exam_type(id),
    FOREIGN KEY (level_id) REFERENCES exam_level(id),
    FOREIGN KEY (country_id) REFERENCES country(id),
    FOREIGN KEY (city_id) REFERENCES city(id),
    FOREIGN KEY (center_id) REFERENCES exam_center(id),
    FOREIGN KEY (parent_session_id) REFERENCES exam_session(id),
    CHECK (exam_date_end IS NULL OR exam_date_end > exam_date_start),
    CHECK (center_id IS NULL OR city_id IS NOT NULL),
    INDEX idx_session_dates (published, exam_date_start, id),
    INDEX idx_session_archive (archive_at),
    INDEX idx_session_match (type_id, country_id, exam_date_start, city_id, center_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE registration_window (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    slot_key VARCHAR(64) NOT NULL,
    label VARCHAR(128) NOT NULL,
    opening_mode ENUM('FIXED_DATE','NOT_ANNOUNCED','ROLLING','ALREADY_OPEN','CONTACT_CENTER','UNKNOWN') NOT NULL,
    start_date DATE,
    start_time TIME,
    timezone VARCHAR(64),
    method ENUM('ONLINE','EMAIL','IN_PERSON','PHONE','POSTAL','OTHER','UNKNOWN') NOT NULL,
    address VARCHAR(1024),
    inheritable BOOLEAN NOT NULL DEFAULT FALSE,
    deleted BOOLEAN NOT NULL DEFAULT FALSE,
    active_key VARCHAR(64) GENERATED ALWAYS AS (IF(deleted, NULL, slot_key)) STORED,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (session_id, active_key),
    FOREIGN KEY (session_id) REFERENCES exam_session(id),
    CHECK ((opening_mode = 'FIXED_DATE') = (start_date IS NOT NULL)),
    CHECK (start_time IS NULL OR start_date IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

-- An official citation is not authorization to fetch that URL.
CREATE TABLE data_source (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    source_url VARCHAR(1024) NOT NULL,
    url_hash BINARY(32) GENERATED ALWAYS AS (UNHEX(SHA2(source_url, 256))) STORED UNIQUE,
    enabled BOOLEAN NOT NULL DEFAULT FALSE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exam_session_source (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    last_verified_at DATETIME(3) NOT NULL,
    UNIQUE (session_id, source_id),
    FOREIGN KEY (session_id) REFERENCES exam_session(id),
    FOREIGN KEY (source_id) REFERENCES data_source(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exam_change_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    actor_id BIGINT,
    snapshot JSON NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (session_id, version)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- V6__public_exam_views.sql
-- Materialize this eligibility boundary so nested inheritance joins do not expand repeatedly.
-- Only eligible rows can contribute windows or suppress a parent card.
CREATE ALGORITHM=TEMPTABLE VIEW visible_exam AS
SELECT s.*, t.brand_id, t.language_id, t.name AS exam_name, b.name AS brand_name,
       l.code AS language_code, g.name AS level_name, n.code AS country_code,
       c.name_en AS city_name, e.center_name
FROM exam_session s
JOIN exam_type t ON t.id = s.type_id AND t.enabled
JOIN exam_brand b ON b.id = t.brand_id AND b.enabled
JOIN exam_language l ON l.id = t.language_id AND l.enabled
JOIN country n ON n.id = s.country_id AND n.enabled
LEFT JOIN exam_level g ON g.id = s.level_id
LEFT JOIN city c ON c.id = s.city_id
LEFT JOIN exam_center e ON e.id = s.center_id
WHERE s.published
  AND (s.level_id IS NULL OR g.enabled)
  AND (s.city_id IS NULL OR c.enabled)
  AND (s.center_id IS NULL OR e.enabled)
  AND EXISTS (SELECT 1 FROM exam_session_source src WHERE src.session_id = s.id);

-- A nearer definition shadows the entire channel, including its inheritance flag.
CREATE VIEW effective_window AS
SELECT w.session_id AS target_id, w.* FROM registration_window w WHERE NOT w.deleted
UNION ALL
SELECT s.id AS target_id, w.*
FROM exam_session s
JOIN visible_exam p ON p.id = s.parent_session_id
JOIN registration_window w ON w.session_id = p.id AND NOT w.deleted AND w.inheritable
WHERE NOT EXISTS (SELECT 1 FROM registration_window own
                  WHERE own.session_id = s.id AND own.active_key = w.slot_key)
UNION ALL
SELECT s.id AS target_id, w.*
FROM exam_session s
JOIN visible_exam p ON p.id = s.parent_session_id
JOIN visible_exam grand ON grand.id = p.parent_session_id
JOIN registration_window w ON w.session_id = grand.id AND NOT w.deleted AND w.inheritable
WHERE NOT EXISTS (SELECT 1 FROM registration_window own
                  WHERE own.session_id IN (s.id, p.id) AND own.active_key = w.slot_key);

-- V7__source_configuration.sql
-- An existing citation never creates a collection scope or a grant.
CREATE TABLE collection_scope (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    country_id BIGINT NOT NULL,
    type_id BIGINT NOT NULL,
    interval_days INT NOT NULL DEFAULT 7,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    recheck_after DATETIME(3),
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT NOT NULL,
    updated_by BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (country_id, type_id),
    FOREIGN KEY (country_id) REFERENCES country(id),
    FOREIGN KEY (type_id) REFERENCES exam_type(id),
    CHECK (interval_days > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- One independent binding per citation and country/exam combination.
CREATE TABLE source_plan (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scope_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    config_snapshot JSON,
    draft_config JSON,
    draft_by BIGINT,
    draft_at DATETIME(3),
    ignored_version INT,
    live_permission_id BIGINT,
    live_hash CHAR(64) CHARACTER SET ascii,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    created_by BIGINT NOT NULL,
    updated_by BIGINT NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (scope_id,source_id),
    FOREIGN KEY (scope_id) REFERENCES collection_scope(id),
    FOREIGN KEY (source_id) REFERENCES data_source(id),
    CHECK (NOT enabled OR (config_snapshot IS NOT NULL AND live_hash IS NOT NULL AND live_permission_id IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE source_permission (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    plan_id BIGINT NOT NULL,
    target_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    allow_access BOOLEAN NOT NULL,
    allow_extract BOOLEAN NOT NULL,
    allow_storage BOOLEAN NOT NULL,
    allow_display BOOLEAN NOT NULL,
    evidence VARCHAR(2000) NOT NULL,
    restrictions VARCHAR(2000) NOT NULL,
    minimum_days INT NOT NULL,
    expires_at DATETIME(3),
    reviewed_by BIGINT NOT NULL,
    reviewed_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    CHECK (minimum_days >= 1),
    INDEX idx_plan_permission (plan_id, target_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE source_plan ADD FOREIGN KEY (live_permission_id) REFERENCES source_permission(id);

CREATE TABLE source_verification (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    source_id BIGINT NOT NULL,
    country_id BIGINT NOT NULL,
    parser_config_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    state ENUM('PENDING_FIRST_RECORD','PENDING_REVIEW','APPROVED') NOT NULL,
    created_at DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE (source_id,country_id,parser_config_hash),
    FOREIGN KEY (source_id) REFERENCES data_source(id),
    FOREIGN KEY (country_id) REFERENCES country(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- B08 must bind an automatic citation to the actual reviewed configuration.
ALTER TABLE exam_session_source ADD COLUMN verification_id BIGINT,
    ADD FOREIGN KEY (verification_id) REFERENCES source_verification(id);

CREATE VIEW public_citation AS
SELECT c.session_id, c.source_id, c.last_verified_at
FROM exam_session_source c
JOIN exam_session s ON s.id=c.session_id
LEFT JOIN collection_scope a ON a.country_id=s.country_id AND a.type_id=s.type_id
LEFT JOIN source_plan p ON p.scope_id=a.id AND p.source_id=c.source_id
LEFT JOIN source_permission r ON r.id=p.live_permission_id AND r.plan_id=p.id
LEFT JOIN source_verification v ON v.id=c.verification_id AND v.source_id=c.source_id
    AND v.country_id=s.country_id AND v.parser_config_hash=p.live_hash
WHERE (a.id IS NULL OR (a.enabled AND (a.recheck_after IS NULL OR c.last_verified_at >= a.recheck_after)))
  AND ((s.entry_type='MANUAL' AND c.verification_id IS NULL)
    OR (p.enabled AND v.state='APPROVED' AND r.allow_display AND r.revoked_at IS NULL
        AND (r.expires_at IS NULL OR r.expires_at > UTC_TIMESTAMP(3))));

CREATE OR REPLACE ALGORITHM=TEMPTABLE VIEW visible_exam AS
SELECT s.*, t.brand_id, t.language_id, t.name AS exam_name, b.name AS brand_name,
       l.code AS language_code, g.name AS level_name, n.code AS country_code,
       c.name_en AS city_name, e.center_name
FROM exam_session s
JOIN exam_type t ON t.id = s.type_id AND t.enabled
JOIN exam_brand b ON b.id = t.brand_id AND b.enabled
JOIN exam_language l ON l.id = t.language_id AND l.enabled
JOIN country n ON n.id = s.country_id AND n.enabled
LEFT JOIN exam_level g ON g.id = s.level_id
LEFT JOIN city c ON c.id = s.city_id
LEFT JOIN exam_center e ON e.id = s.center_id
WHERE s.published
  AND (s.level_id IS NULL OR g.enabled)
  AND (s.city_id IS NULL OR c.enabled)
  AND (s.center_id IS NULL OR e.enabled)
  AND EXISTS (SELECT 1 FROM public_citation src WHERE src.session_id = s.id);

-- V8__collection_dispatch.sql
-- A plan's cadence is independent of the shared URL and host budgets.
CREATE TABLE collection_schedule (
    plan_id BIGINT PRIMARY KEY,
    next_run_at DATETIME(3),
    priority TINYINT NOT NULL DEFAULT 2,
    last_success_at DATETIME(3),
    consecutive_failures INT NOT NULL DEFAULT 0,
    paused_reason VARCHAR(48),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    INDEX due (next_run_at, plan_id)
) ENGINE=InnoDB;

-- Existing V7 plans have no recorded execution history. Do not backfill a poll.
INSERT INTO collection_schedule(plan_id,next_run_at,priority)
SELECT p.id, TIMESTAMPADD(DAY,s.interval_days,UTC_TIMESTAMP(3)),3
FROM source_plan p JOIN collection_scope s ON s.id=p.scope_id
WHERE p.enabled AND s.enabled;

CREATE TABLE source_request_state (
    normalized_url_hash CHAR(64) CHARACTER SET ascii PRIMARY KEY,
    last_attempt_at DATETIME(3) NOT NULL,
    last_success_at DATETIME(3),
    next_allowed_at DATETIME(3) NOT NULL,
    last_http_status SMALLINT,
    last_task_id BIGINT NOT NULL,
    accepting BOOLEAN NOT NULL DEFAULT FALSE,
    version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB;

CREATE TABLE collection_host (
    host VARCHAR(253) CHARACTER SET ascii PRIMARY KEY,
    running_task_id BIGINT,
    next_allowed_at DATETIME(3) NOT NULL
) ENGINE=InnoDB;

-- One consumer per plan and purpose. A single request_id can serve several consumers.
CREATE TABLE collection_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    plan_id BIGINT NOT NULL,
    purpose ENUM('ONLINE_TEST','COLLECTION') NOT NULL,
    plan_version BIGINT NOT NULL,
    scope_version BIGINT NOT NULL,
    config_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    permission_id BIGINT NOT NULL,
    normalized_url_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    host VARCHAR(253) CHARACTER SET ascii NOT NULL,
    priority TINYINT NOT NULL,
    scheduled_at DATETIME(3) NOT NULL,
    status ENUM('PENDING','RUNNING','SUCCESS','FAILED','CANCELLED','SKIPPED','INTERRUPTED') NOT NULL DEFAULT 'PENDING',
    phase ENUM('INITIALIZING','FETCHING','PARSING','STAGING','VALIDATING','PUBLISHING','FINISHED') NOT NULL DEFAULT 'INITIALIZING',
    request_id BIGINT,
    reason VARCHAR(48),
    finished_at DATETIME(3),
    active_slot TINYINT GENERATED ALWAYS AS (IF(status IN ('PENDING','RUNNING'),1,NULL)) STORED,
    UNIQUE (plan_id,purpose,active_slot),
    INDEX ready (status,scheduled_at,priority),
    INDEX participants (normalized_url_hash,status),
    INDEX inflight (request_id,status),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    CHECK (priority BETWEEN 1 AND 3)
) ENGINE=InnoDB;

-- V9__collection_staging.sql
-- A batch belongs to one authorized task. No response bodies or raw row dumps.
CREATE TABLE collection_batch (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL UNIQUE,
    plan_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    country_id BIGINT NOT NULL,
    type_id BIGINT NOT NULL,
    parser_config_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    status ENUM('STAGING','READY','QUARANTINED') NOT NULL DEFAULT 'STAGING',
    complete BOOLEAN NOT NULL DEFAULT FALSE,
    record_count INT NOT NULL,
    valid_count INT NOT NULL,
    issue_count INT NOT NULL,
    reason VARCHAR(64),
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,
    FOREIGN KEY (task_id) REFERENCES collection_task(id),
    FOREIGN KEY (plan_id) REFERENCES source_plan(id),
    FOREIGN KEY (source_id) REFERENCES data_source(id),
    FOREIGN KEY (country_id) REFERENCES country(id),
    FOREIGN KEY (type_id) REFERENCES exam_type(id),
    CHECK (record_count=valid_count+issue_count AND valid_count>=0 AND issue_count>=0),
    CHECK ((status='READY')=complete),
    INDEX idx_batch_scope (source_id,country_id,parser_config_hash,status,id),
    INDEX idx_batch_cleanup (status,updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE exam_staging (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    batch_id BIGINT NOT NULL,
    row_number_in_batch INT NOT NULL,
    exam_name VARCHAR(200) NOT NULL,
    exam_date_start DATE,
    exam_date_end DATE,
    city_name VARCHAR(128),
    normalized_data JSON NOT NULL,
    validation_status ENUM('VALID','REVIEW_REQUIRED') NOT NULL,
    issues JSON NOT NULL,
    created_at DATETIME(3) NOT NULL,
    FOREIGN KEY (batch_id) REFERENCES collection_batch(id),
    UNIQUE (batch_id,row_number_in_batch),
    INDEX idx_staging_review (batch_id,validation_status,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Downstream review must additionally recheck the live permission and configuration.
CREATE VIEW reviewable_batch AS
SELECT b.* FROM collection_batch b JOIN collection_task t ON t.id=b.task_id
WHERE b.complete AND b.status='READY' AND t.status='SUCCESS' AND t.purpose='COLLECTION'
  AND t.plan_id=b.plan_id AND t.config_hash=b.parser_config_hash;

-- V10__review_and_publication.sql
-- Claim and disposition change in the same transaction as the session writes.
ALTER TABLE collection_batch
    ADD observed_at DATETIME(3),
    ADD handling ENUM('NEW','WAITING','APPLIED','REJECTED','SUPERSEDED') NOT NULL DEFAULT 'NEW',
    ADD INDEX idx_batch_handling (handling,status,id);
ALTER TABLE source_verification ADD archive_timezone VARCHAR(64);
ALTER TABLE exam_session_source ADD missing_count INT NOT NULL DEFAULT 0,
    ADD INDEX idx_verified_sessions (verification_id,session_id);
ALTER TABLE source_plan
    ADD missing_percent INT, ADD missing_minimum INT, ADD missing_absolute INT,
    ADD CHECK (missing_percent BETWEEN 1 AND 100 AND missing_minimum>0 AND missing_absolute>0);
INSERT INTO system_setting(setting_key,setting_value) VALUES
    ('review.missing_percent','30'), ('review.missing_minimum','5'), ('review.missing_absolute','100');

CREATE TABLE review_task (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    kind ENUM('FIRST_BATCH','BULK_MISSING','ANOMALY','CONFLICT','MISSING','MANUAL_CHECK') NOT NULL,
    subject_key CHAR(64) CHARACTER SET ascii NOT NULL,
    content_hash CHAR(64) CHARACTER SET ascii NOT NULL,
    verification_id BIGINT,
    batch_id BIGINT,
    staging_id BIGINT,
    session_id BIGINT,
    business_version BIGINT NOT NULL,
    reason VARCHAR(256) NOT NULL,
    status ENUM('PENDING','COMPLETED','CANCELLED') NOT NULL DEFAULT 'PENDING',
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    resolved_by BIGINT,
    resolved_at DATETIME(3),
    result VARCHAR(64),
    pending_key CHAR(64) CHARACTER SET ascii GENERATED ALWAYS AS
        (IF(status='PENDING',subject_key,NULL)) STORED UNIQUE,
    INDEX idx_task_pool (status,kind,updated_at),
    INDEX idx_review_history (subject_key,id),
    INDEX idx_review_batch (batch_id),
    INDEX idx_review_session (session_id,status),
    INDEX idx_review_scope (verification_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- A missing source is suspended independently. Other approved citations may still support the session.
CREATE OR REPLACE VIEW public_citation AS
SELECT c.session_id, c.source_id, c.last_verified_at
FROM exam_session_source c
JOIN exam_session s ON s.id=c.session_id
LEFT JOIN collection_scope a ON a.country_id=s.country_id AND a.type_id=s.type_id
LEFT JOIN source_plan p ON p.scope_id=a.id AND p.source_id=c.source_id
LEFT JOIN source_permission r ON r.id=p.live_permission_id AND r.plan_id=p.id
LEFT JOIN source_verification v ON v.id=c.verification_id AND v.source_id=c.source_id
    AND v.country_id=s.country_id AND v.parser_config_hash=p.live_hash
WHERE c.missing_count < 3 AND (a.id IS NULL OR (a.enabled AND (a.recheck_after IS NULL OR c.last_verified_at >= a.recheck_after)))
  AND ((s.entry_type='MANUAL' AND c.verification_id IS NULL)
    OR (p.enabled AND v.state='APPROVED' AND r.allow_display AND r.revoked_at IS NULL
        AND (r.expires_at IS NULL OR r.expires_at > UTC_TIMESTAMP(3))));
CREATE OR REPLACE VIEW reviewable_batch AS
SELECT b.* FROM collection_batch b JOIN collection_task t ON t.id=b.task_id
WHERE b.complete AND b.status='READY' AND t.status='SUCCESS' AND t.purpose='COLLECTION'
  AND t.plan_id=b.plan_id AND t.config_hash=b.parser_config_hash;

-- V11__audit_retention_dashboard.sql
ALTER TABLE operation_log
    ADD category ENUM('OPERATION','LOGIN') NOT NULL DEFAULT 'OPERATION',
    ADD status ENUM('SUCCESS','FAILED') NOT NULL DEFAULT 'SUCCESS',
    ADD INDEX idx_operation_actor (actor_id,created_at),
    ADD INDEX idx_operation_filter (category,status,created_at);

CREATE TABLE scheduled_task_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    action VARCHAR(64) NOT NULL,
    status ENUM('SUCCESS','FAILED') NOT NULL,
    actor_id BIGINT,
    affected BIGINT NOT NULL,
    details JSON,
    created_at DATETIME(3) NOT NULL,
    INDEX idx_job_time (created_at),
    INDEX idx_job_filter (action,status,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Project the terminal task state once. Recovery can still correct an interrupted task.
ALTER TABLE collection_task
    ADD actor_id BIGINT,
    ADD http_status SMALLINT,
    ADD log_retired BOOLEAN NOT NULL DEFAULT FALSE,
    ADD INDEX idx_task_finished (log_retired,finished_at),
    ADD INDEX idx_task_actor (actor_id,finished_at);
CREATE VIEW collection_log AS
SELECT id,plan_id,actor_id,purpose,status,phase,reason,http_status,request_id,finished_at AS created_at
FROM collection_task WHERE finished_at IS NOT NULL AND active_slot IS NULL AND NOT log_retired;

CREATE VIEW audit_event AS
SELECT id,category,action,status,actor_id,target_id,NULL AS request_id,NULL AS http_status,
       NULL AS phase,NULL AS reason,NULL AS affected,NULL AS details,created_at FROM operation_log
UNION ALL
SELECT id,'COLLECTION',purpose,status,actor_id,plan_id,request_id,http_status,phase,reason,NULL,NULL,created_at
FROM collection_log
UNION ALL
SELECT id,'SCHEDULE',action,status,actor_id,NULL,NULL,NULL,NULL,NULL,affected,CAST(details AS CHAR),created_at
FROM scheduled_task_log;

ALTER TABLE source_plan ADD staging_limit_days INT, ADD CHECK (staging_limit_days > 0);
ALTER TABLE collection_batch
    ADD removed_rows INT NOT NULL DEFAULT 0,
    ADD purged_at DATETIME(3),
    ADD INDEX idx_purge (purged_at,updated_at);
ALTER TABLE review_task ADD INDEX idx_review_retention (batch_id,status,resolved_at);

CREATE TABLE retention_policy (
    id BIGINT PRIMARY KEY,
    published_days INT NOT NULL DEFAULT 7,
    rejected_days INT NOT NULL DEFAULT 30,
    batch_days INT NOT NULL DEFAULT 180,
    collection_days INT NOT NULL DEFAULT 180,
    schedule_days INT NOT NULL DEFAULT 90,
    login_days INT NOT NULL DEFAULT 180,
    operation_days INT NOT NULL DEFAULT 365,
    application_days INT NOT NULL DEFAULT 30,
    error_days INT NOT NULL DEFAULT 90,
    schedule_zone VARCHAR(64) NOT NULL DEFAULT 'Asia/Shanghai',
    last_cleanup_date DATE,
    updated_by BIGINT,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    version BIGINT NOT NULL DEFAULT 0,
    CHECK (id=1 AND published_days>0 AND rejected_days>0 AND batch_days>=GREATEST(published_days,rejected_days)
           AND collection_days>0 AND schedule_days>0 AND login_days>0 AND operation_days>0
           AND application_days>0 AND error_days>0)
) ENGINE=InnoDB;
INSERT INTO retention_policy(id) VALUES(1);

-- Counts and drill-downs share the same eligibility rules.
CREATE VIEW active_scope AS
SELECT a.id,a.country_id,a.type_id,t.brand_id FROM collection_scope a
JOIN country c ON c.id=a.country_id AND c.enabled
JOIN exam_type t ON t.id=a.type_id AND t.enabled
JOIN exam_brand b ON b.id=t.brand_id AND b.enabled
JOIN exam_language l ON l.id=t.language_id AND l.enabled
WHERE a.enabled;

CREATE OR REPLACE VIEW reviewable_batch AS
SELECT b.* FROM collection_batch b JOIN collection_task t ON t.id=b.task_id
WHERE b.complete AND b.status='READY' AND b.purged_at IS NULL AND t.status='SUCCESS' AND t.purpose='COLLECTION'
  AND t.plan_id=b.plan_id AND t.config_hash=b.parser_config_hash;

-- 上面的全部迁移由本脚本手工导入。登记 V11 基线供 Flyway 继续管理 V12 及以上。
CREATE TABLE flyway_schema_history (
    installed_rank INT NOT NULL PRIMARY KEY,
    version VARCHAR(50),
    description VARCHAR(200) NOT NULL,
    type VARCHAR(20) NOT NULL,
    script VARCHAR(1000) NOT NULL,
    checksum INT,
    installed_by VARCHAR(100) NOT NULL,
    installed_on TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    execution_time INT NOT NULL,
    success BOOL NOT NULL,
    INDEX flyway_schema_history_s_idx (success)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
AS SELECT 1 AS installed_rank,
          '11' AS version,
          '<< Flyway Baseline >>' AS description,
          'BASELINE' AS type,
          '<< Flyway Baseline >>' AS script,
          NULL AS checksum,
          SUBSTRING_INDEX(CURRENT_USER(), '@', 1) AS installed_by,
          CURRENT_TIMESTAMP AS installed_on,
          0 AS execution_time,
          TRUE AS success;

-- 导入成功时显示 version=11、type=BASELINE、success=1。
SELECT version, type, success FROM flyway_schema_history ORDER BY installed_rank;
