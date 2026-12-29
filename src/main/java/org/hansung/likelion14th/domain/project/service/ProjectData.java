package org.hansung.likelion14th.domain.project.service;

import java.util.List;
import java.util.Objects;

/**
 * DB에서 읽은 프로젝트 데이터. Redis에 JSON으로 그대로 보관한다(ADR-0013).
 *
 * <p>엔티티를 넣지 않는다(지연 로딩 프록시). 이미지는 완성된 URL이 아니라 {@code objectKey}만 둔다.
 * URL은 응답 때마다 {@link ProjectImageUrlResolver}가 만들므로, {@code baseUrl}이 바뀌어도 옛 URL이 남지 않는다.
 * 형식을 바꾸면 캐시 키의 버전(v1)을 올린다.
 */
public final class ProjectData {
    private ProjectData() {}

    /** 목록. 배열을 바로 넣지 않고 감싸서 역직렬화할 타입을 분명히 한다. */
    public record Cards(List<Card> cards) {
        public Cards {
            cards = List.copyOf(Objects.requireNonNull(cards, "cards"));
        }
    }

    /** objectKey는 대표 이미지가 없으면 null이다. */
    public record Card(Long projectId, String name, String tagline, String objectKey) {
        public Card {
            Objects.requireNonNull(projectId, "projectId");
        }
    }

    public record Detail(Long projectId, String name, String tagline, String description, List<Image> images) {
        public Detail {
            Objects.requireNonNull(projectId, "projectId");
            images = List.copyOf(Objects.requireNonNull(images, "images"));
        }
    }

    public record Image(Long imageId, String objectKey, String altText, int sortOrder) {
        public Image {
            Objects.requireNonNull(imageId, "imageId");
            Objects.requireNonNull(objectKey, "objectKey");
        }
    }
}
